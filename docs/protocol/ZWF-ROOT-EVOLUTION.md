# ZWF contact root evolution, versions 2 and 3

Every connection between two contacts derives its transport keys from the
contact's **root key**. Until Android 3.0.15 the root was the master key
agreed at pairing and never changed, so anyone who copied it from a device
(an unlocked phone, a backup file and its passphrase, a memory image) could
authenticate as either party in every later connection until the two
re-paired. Root evolution replaces the root, inside an authenticated
connection and with fresh hybrid key material, so that a copy of an older
root stops authenticating once the two peers have run one evolution that the
copier did not take part in.

This document is the reference for every implementation. Version 1 of the
record format was a development format of 3.0.15 that never shipped; a
receiver ignores it like any other unknown version. Version 2 shipped in
3.0.15. Version 3 (Android 3.0.19) is the same protocol with one change: the
key that the proofs and the pending-root id are made with is derived beside
the new root instead of from it, so the new root is not an input of any
record of the evolution that produces it. Transport use of the new root
starts only after Alice has verified Bob's RESP; from then on a frame under
the new root can complete the evolution on Bob's side instead of the
CONFIRM (see "Which root a connection uses"), as in version 2. Up to 3.0.19
version 3 was used only between two peers that both announced it. From
3.0.20 version 3 is the only version that is sent or accepted, and a side
gives a contact no user record before that contact has announced version 3
on the connection (see "Version negotiation").

## Terms

- **Epoch.** The root agreed at pairing is the root of epoch 0. Each completed
  evolution produces the root of the next epoch.
- **Current root.** The root of the contact's current epoch `e`.
- **Pending root.** The root of epoch `e + 1` while it is not yet in use on
  both sides.
- **Alice / Bob.** The roles of the pairing, decided by the order of the two
  author ids (the same roles the ZWF direction keys use, and the same rule
  that makes Alice the only side that dials over Tor, `ZtpPoller`). Alice
  starts every evolution; Bob answers.

## What each side stores

Per contact: the current epoch and root, and at most one pending root with a
flag saying whether the peer has proved it holds it. On Android the pairing
root stays in the contact's pairing row (it is the root of epoch 0 and the key
voice memos are wrapped under, see VOICE_MEMO_V2.md); the current root of an
epoch above 0 and the pending root are kept in rows of their own
(`DatabaseComponent.PCS_SLOT_TRANSPORT_ROOT` and
`PCS_SLOT_TRANSPORT_ROOT_PENDING`). All of them are deleted with the contact.

Every change checks, in the same transaction, the epoch it starts from, so two
connections to the same contact never interleave two changes. A version 3 pending root is stored with
its confirmation key and its pending-id key (in the `chainKey` and the
`dhPrivateKey` columns of the pending row, which nothing else reads for that
row, with bit 1 of `previousChainLength` set; bit 0 is the proved flag, as
before), so that a later connection can still make and check its pending-root
id and its DONE. A row written by an earlier release has neither bit 1 nor
separate keys and reads as version 2; from 3.0.20 such a row is only
completed or replaced, never used for a version 2 proof (see "Across an
update"). A row with bit 1 set and no 32-byte
value in the `dhPrivateKey` column, which only development builds of this
cycle wrote, reads as version 3 with its confirmation key standing in as
its id key. Both keys are deleted with the pending
row when the root is promoted or dropped. Bob's pending
root is always unproved by Alice (he stores it before Alice has seen it);
Alice's pending root is always proved by Bob (she stores it only after
checking his proof). While a copy of the database is being written
(`RootKeyStore.beginSnapshot`) every change is refused.

## Key schedule

`KDF` is `CryptoComponent.deriveKey` (BLAKE2b-256 keyed with the key) and `H`
is `CryptoComponent.hash` (unkeyed BLAKE2b-256); both prefix the label and every
input with its uint32 length. `u64(x)` is a big-endian 64-bit integer.

```
transport(0)  = root(0)
transport(e)  = KDF("org.zerionproject.transport/ROOT_EPOCH_TRANSPORT_V1", root(e), u64(e))   e >= 1
chain(e)      = KDF("org.zerionproject.transport/ROOT_EPOCH_CHAIN_V1", root(e), u64(e))
transcript    = H("org.zerionproject.transport/ROOT_EVOLVE_TRANSCRIPT_V1",
                  [0x02], u64(e), x25519_A, ek_A, x25519_B, ct)
dh            = H("org.zerionproject.transport/ROOT_EVOLVE_DH_V1",
                  X25519(own, peer), x25519_A, x25519_B)
root(e + 1)   = KDF("org.zerionproject.transport/ROOT_EVOLVE_V1", chain(e),
                  u64(e + 1), ss, dh, transcript)
confirm(e+1)  = KDF("org.zerionproject.transport/ROOT_EVOLVE_CONFIRM_KEY_V1", root(e + 1))      version 2, up to 3.0.19
idkey(e+1)    = confirm(e + 1)                                                             version 2
confirm(e+1)  = KDF("org.zerionproject.transport/ROOT_EVOLVE_CONFIRM_KEY_V3", chain(e),
                  u64(e + 1), ss, dh, transcript)                                          version 3
idkey(e+1)    = KDF("org.zerionproject.transport/ROOT_PENDING_ID_KEY_V3", chain(e),
                  u64(e + 1), ss, dh, transcript)                                          version 3
```

The transcript's first input is the record version byte of the evolution
(`0x02` or `0x03`), so the two versions never produce the same root from the
same exchange. In version 3 `root(e + 1)`, `confirm(e + 1)` and
`idkey(e + 1)` are three outputs of the same keyed KDF over the same material
under distinct labels: holding one gives nothing about the others, and
`root(e + 1)` is not an input of any MAC sent in the evolution records. The
confirmation key is used only inside the evolution that produces the root
(RESP, CONFIRM, DONE); the pending-id key is used on every later connection
while the root is pending (HELLO, INIT), so the two have keys of their own
and neither of them is used across both. The one exception is a pending row
without an id key, which only development builds of this cycle wrote (see
"What each side stores"): there the confirmation key also names the pending
root. In version 2 the id is a MAC under
the confirmation key, as in earlier releases. From 3.0.20 no version 2 root
is derived and no version 2 proof is made or checked; the only version 2
value still computed is the id of a version 2 pending root stored before the
update, under `confirm(e + 1)` of that stored root. `ss` is the
ML-KEM-768 shared secret Bob encapsulates to Alice's ephemeral encapsulation
key `ek_A`; `ct` is its ciphertext. `x25519_A` and `x25519_B` are ephemeral
X25519 public keys. The new root therefore depends on the previous root and on
fresh classical and post-quantum secrets that a party holding only the
previous root cannot compute.

The proofs are MACs of `u64(e + 1)` under `confirm(e + 1)`, the pending-root
id a MAC of `u64(e + 1)` under `idkey(e + 1)`:

| Proof | Key | Label |
| --- | --- | --- |
| Bob's confirmation (RESP) | `confirm(e + 1)` | `org.zerionproject.transport/ROOT_EVOLVE_RESPONDER_CONFIRM_V1` |
| Alice's confirmation (CONFIRM) | `confirm(e + 1)` | `org.zerionproject.transport/ROOT_EVOLVE_INITIATOR_CONFIRM_V1` |
| Bob's completion (DONE) | `confirm(e + 1)` | `org.zerionproject.transport/ROOT_EVOLVE_RESPONDER_DONE_V1` |
| Pending-root id (HELLO, INIT) | `idkey(e + 1)` | `org.zerionproject.transport/ROOT_PENDING_ID_V1` |

**Domain separation.** The root of an epoch above 0 is never used directly as
a MAC or KDF key for two purposes: the transport keys come from
`transport(e)`, the next root from `chain(e)`, the proofs from
`confirm(e + 1)` and the pending-root id from `idkey(e + 1)`. In version 2
`confirm(e + 1)` is a subkey of the new root, so the new root is an input of
the proofs of its own evolution, and the pending-root id is under the same
subkey; version 3 removes both. The ZWF direction keys of epoch `e` are
`KDF(DIR_{A,B}_{ROOT,TAG,HEADER}, transport(e))`. Epoch 0 keeps the direction
keys from the pairing root itself, which is what peers without root evolution
use; the pairing root's other uses are one-shot pairing MACs under labels of
their own and the voice-memo wrap key, which both peers must keep deriving
from the pairing root for memos to stay readable.

## Records

The records travel as ZMM records of type `0xF4` (`TYPE_ROOT_EVOLUTION`), only
in frames that carry a post-quantum secret. A receiver drops a record of this
type that arrives in the classical opening frame, as it drops any record but
cover there. Layout, big-endian:

```
version[1] = 0x02 or 0x03   kind[1]   epoch[8]   body
```

| Kind | Sender | Body |
| --- | --- | --- |
| 1 HELLO | both | `pendingId[32] flags[1]`; the id is all zero when no root is pending; flag `0x01` asks the peer for its ML-DSA identity key; flag `0x02` says the sender accepts version 3 evolutions, and from 3.0.20 a HELLO without it is refused |
| 2 INIT | Alice | `replaces[32] x25519_A[32] ek_A[1184]`; `replaces` is the pending-root id Bob showed in his HELLO on this connection, all zero when he showed none |
| 3 RESP | Bob | `x25519_B[32] ct[1088] bobConfirm[32]` |
| 4 CONFIRM | Alice | `aliceConfirm[32]` |
| 5 DONE | Bob | `bobDone[32]` |
| 6 IDENTITY_FIRST | both | the first 1008 bytes of `mlDsaPublicKey[1952] ed25519Signature[64]`; epoch 0 |
| 7 IDENTITY_SECOND | both | the last 1008 bytes of the same; epoch 0 |

HELLO and the identity records are always sent as version 2. From 3.0.20
INIT, RESP, CONFIRM and DONE are sent only as version 3, and a version 2
INIT, RESP, CONFIRM or DONE is malformed, as is a version 3 HELLO or
identity record. A malformed record, and a record of an unknown version, is
ignored. Up to 3.0.19 INIT, RESP, CONFIRM and DONE carried the version of
the evolution they belonged to, 2 or 3. Each record fits one ZWF frame; the identity is split in two
because it does not.

## Protocol

**HELLO is built when it leaves.** Each side queues HELLO at the start of a
connection, but its content (epoch, pending-root id, flags) is read from the
store at the moment the record is encrypted, in the first post-quantum frame.
A post-quantum frame can only be sent after the peer's first frame has been
received, and the peer sends its first frame only after loading its keys for
the connection. A HELLO therefore never describes a state older than the
peer's own view when it started that connection. Nothing is ever decided on a
HELLO alone that cannot be undone, except the one case below where this
ordering makes the decision safe.

On HELLO from a peer at the same epoch `e`:

- If this side holds a pending root and the peer's id proves the same root,
  Bob makes the pending root current, deletes the root of `e` and sends DONE.
  Alice waits for DONE or for a stream under the new root.
- If Bob holds a pending root the peer does not show, Bob does nothing: a
  HELLO from a parallel connection may have been built before Bob stored it,
  and Alice may be about to confirm it. Only an INIT that names the root
  replaces it (below).
- If Alice holds a proved pending root the peer does not show, and that root
  was already stored when this connection started, Alice drops it: Bob's
  HELLO was built after Alice's first frame on this connection, so after Bob
  stored the root, and Bob can only lack a root he stored by losing it (a
  write lost to a power cut, an older copy restored). A root stored after the
  connection started is kept, since the HELLO may predate it. Alice then
  offers again on the same connection.
- Otherwise, if Alice holds no pending root, she may start an evolution: not
  while evolution is paused, not while another connection to the contact has
  an offer in flight, and not within ten minutes of the last evolution with
  the contact unless she or the peer is waiting for one (see Evolution before
  records). Alice sends INIT with fresh ephemeral keys and, in `replaces`,
  the pending-root id Bob showed (or zero).

On INIT, Bob (at epoch `e`, not rate-limited, see below) answers if he holds
no pending root, or if `replaces` names the pending root he holds. He then
computes `root(e + 1)`, **stores it as pending before** sending RESP with his
confirmation; storing replaces the named root. An INIT that names a root Bob
does not hold while he holds another is ignored: it was built before Bob's
HELLO reached Alice, and her next HELLO will carry his id. Replacing is safe
because Alice offers only while she holds no pending root and no offer is in
flight on another connection, and Alice never acquires a root whose offer has
ended: an INIT therefore proves that Alice never stored the root it names and
never will.

On RESP, Alice computes the same root, checks Bob's confirmation, **stores the
root as pending and proved before** sending CONFIRM, and wipes her ephemeral
keys. On CONFIRM, Bob checks Alice's proof, makes the pending root current,
deletes the root of `e` and sends DONE. On DONE, Alice does the same.

**Which root a connection uses.** Alice dials under her pending root once Bob
has proved it (her pending root is always proved), and under her current root
otherwise. After `PENDING_DIAL_FALLBACK_AFTER` (2) consecutive dials under
the pending root that ended without a frame of Bob's authenticating, one dial
goes out under the current root, and the alternation continues until a dial
authenticates: Bob recognises both roots while an evolution is open, so Alice
reaches him under whichever he still holds. The side that accepts a
connection answers under the root the dialler's tag was made with, so both
directions of a connection always use a root both peers hold. Incoming tags
are recognised under the current and the pending root. When the first frame
of a peer's stream authenticates under the pending root, the pending root is
made current and the previous root deleted: the peer would not use it unless
it held it.

**Rate limit.** Bob answers at most `MAX_ANSWERS_PER_INTERVAL` (6, 3 up to
3.0.18) offers per contact per `ANSWER_INTERVAL_MS` (10 minutes). An honest
Alice offers once per connection, so the burst covers a few connections that
die before completing; a holder of a copied root cannot make Bob encapsulate,
agree and write roots at frame rate. An offer Bob does not answer counts, for
the side that waits, like any other evolution that did not complete.

**What is remembered in memory per contact.** The time of the last evolution
that the ten minute offer limit reads, the answers the rate limit counts, the
dials counted for the pending-root fallback and for the out-of-sync mark
(see "Keys out of sync"), a connection noted as stalled or as ended beside
another, and a remembered pause of the peer are kept in memory per contact
(`RootEvolutionManager`). They start afresh after a restart of the app, and
from 3.0.19 also when the contact is removed or its keys are replaced by a
re-key: `ContactManagerImpl.rekeyContact` attaches a
`ContactKeysReplacedEvent`, and on it, as on `ContactRemovedEvent`, the
transport layer drops all of them for that contact
(`RootEvolutionManager.forget`, called from `ZtpSessionProviderImpl`). A
dial that has not authenticated when its contact is removed is not closed
by the removal and can still add one failed dial to the new, empty count
when it ends.

## Evolution before records

Up to 3.0.18 an evolution was attempted at the start of a connection and user
records were sent whether or not it completed. A party that held a copied
root and could withhold traffic (drop the RESP, hold back one direction so
that no HELLO arrives, or simply leave a long connection alone) could
therefore keep the copy valid for as long as it liked while the two peers
kept exchanging records. From 3.0.19 an evolution that is due comes first.

A 3.0.19 side sets flag `0x04` in every HELLO. A side applies the waiting
rules below to a contact that has ever sent a HELLO with that flag; this is
kept per contact and never cleared, so a HELLO without the flag, or a
connection on which no HELLO arrives, does not switch it off. The HELLO is a
record inside the authenticated stream, so a party that cannot forge frames
cannot change its flags.

- **The peer's HELLO comes first.** From 3.0.20 this holds for every
  contact, paused sides included, and is described under "Version
  negotiation"; what follows is the rule as it was in 3.0.19 and as it still
  applies to a contact recorded as waiting for evolutions. For a contact
  that has ever sent a HELLO, or whose root has evolved, a side that is not
  paused sends no user record
  on a connection before the peer's first HELLO of that connection has
  arrived (or an evolution with the contact has completed, which needs the
  peer's records as well), and closes the connection if the HELLO has not
  arrived `EVOLUTION_DEADLINE_MS` (30 seconds) after the connection
  started. Records are not even taken from the store
  before that, so nothing is marked as sent that never left. A party that
  holds back one direction from the first frame therefore stops both. Such a
  connection, if the peer's stream authenticated on it and this side did not
  close it as redundant, counts as a stalled connection (see "Renewal that
  does not complete", which also lists the connections that are not
  counted) when the peer waits for evolutions, and for a peer not
  known to wait only when the hold ran to its deadline. In neither case does
  it clear the out-of-sync mark: without the greeting the connection says
  nothing about the peer's keys. A HELLO without flag `0x04` but with flag
  `0x02` releases the hold and is no stall.
- **Due.** An evolution with a contact is due when
  `MIN_EVOLUTION_INTERVAL_MS` (ten minutes) or more have passed since this
  side last made a new root current with that contact, when it never did, or
  when the stored time lies in the future. The time is stored per contact. A
  side for which an evolution is due sets flag `0x10` in its HELLO, and an
  evolution is due for a side whose peer set it.
- **At the start of a connection.** If an evolution is due and neither side
  is paused, a side keeps sending only evolution records and cover frames
  until the evolution has completed for it on any connection: the new root
  is its current root and the old one is deleted. For Bob that is on
  CONFIRM, for Alice on DONE, for either on a HELLO or a first frame of a
  peer stream that proves the peer holds the new root. Alice's proved
  pending root does not count, since Bob has not confirmed it yet. Alice
  offers on a HELLO with flag `0x10` even if her own ten minute limit has
  not passed; the flag counts only in a HELLO of the epoch this side is at.
  If the evolution has not completed 30 seconds after the peer's HELLO
  arrived, the side closes the connection, and the dialler waits before the
  next dial as it does after a dial that failed, so a blocked evolution does
  not turn into a tight loop of connections. A connection that closes while
  another one to the contact is open is not counted this way.
- **Trying again on the same connection.** While Bob waits he repeats his
  HELLO every `EVOLUTION_NUDGE_MS` (five seconds). On such a HELLO Alice,
  if she is not paused, is at the same epoch and holds no pending root,
  makes an offer she could not make at first (another connection to the
  contact still owned one), or gives up an offer that got no answer for
  three of those intervals and makes a new one. If the HELLO shows the root
  she already holds as proved, she sends her CONFIRM again. So these cases
  resolve within seconds instead of after a reconnect.
- **On an open connection.** `LIVE_EVOLUTION_INTERVAL_MS` (one hour) after
  the last evolution, Alice offers again on the open connection and Bob sends
  a HELLO with flag `0x10`. Records keep flowing during this evolution, but
  a side closes the connection if it has not completed within 30 seconds,
  and the reconnect then falls under the rules above.
- **Paused.** A side whose evolutions are paused (below), or that is writing
  a copy of the account at that moment, sets flag `0x08` in its HELLO and
  neither waits nor is waited for. A side that becomes paused on an open
  connection says so in a HELLO at its next hourly check, or as soon as the
  peer asks it for an evolution, and the peer then expects no evolution on
  that connection until a HELLO without the flag or an offer arrives.
- **Earlier releases.** Up to 3.0.19 a peer that never sent flag `0x04` was
  not waited for beyond its HELLO, because 3.0.15 to 3.0.18 pause for seven
  days after a backup and cannot say so. From 3.0.20 such a peer is refused
  (see "Version negotiation").

What this gives: a side sends only after its own root has been replaced, so
holding back the evolution holds back the records too. A party with a copied
root that only drops or delays traffic has two choices, to let an evolution
complete, after which its copy authenticates nothing, or to stop the pair
from exchanging records, which they notice. How a rotation that keeps
failing is shown to them is in "Renewal that does not complete". What it
does not give is in Limits.

Evolution records leave on a lane of their own that is never held back
(`ZppSendScheduler`), so two sides that both wait can still complete the
evolution they are waiting for.

**Identity exchange.** A side whose contact record has no ML-DSA key for the
peer sets the HELLO flag; the peer answers once per connection with its
ML-DSA-65 public key and an Ed25519 signature over it by its author key under
the label `org.zerionproject.transport/CONTACT_ML_DSA_IDENTITY_V1`. The
receiver records the key only if the signature verifies under the author key
it already holds for the contact, and never replaces a key it knows. This is
how contacts paired before both devices had hybrid identities come to share
version 2 safety numbers.

## Version negotiation

There was no capability signal for root evolution before 3.0.19, and the
contact's messaging minor version describes the messaging client, not the
transport, so version 3 is announced in the HELLO itself: a side on 3.0.19
or later sets flag `0x02` in every HELLO. Earlier releases ignore flags they
do not know and records of a version they do not know. Flags `0x04`, `0x08`
and `0x10` belong to Evolution before records.

From 3.0.20 the flag is required:

- **The greeting comes first, for every contact.** On every connection a
  side sends no user record to a contact, and accepts none from it, until
  that contact's HELLO with flag `0x02` has arrived on the connection. The
  one exception is a contact already recorded as waiting for evolutions
  (it has sent flag `0x04`, which only 3.0.19 and later send); records flow
  to and from it as described in "Evolution before records". A user record
  that arrives before the greeting is dropped unacknowledged, so the sender
  sends it again on a later connection. Until the greeting has arrived the
  side also ignores the contact's INIT, RESP, CONFIRM, DONE and identity
  records; a conforming peer always sends its HELLO before them. If no HELLO
  has arrived `EVOLUTION_DEADLINE_MS` (30 seconds) after the connection
  started, the side closes the connection and the dialler backs off as after
  a failed dial. If the record of whether the contact waits for evolutions
  cannot be read, the contact is treated as not recorded, so the greeting is
  required.
- **A greeting without the flag is refused.** A HELLO without flag `0x02`
  marks the contact as needing an update and closes the connection; nothing
  else in the HELLO is acted on and no record of the contact is accepted on
  that connection. The mark is stored per contact in the settings of the
  transport (`RootKeyStore.markUpdateRequired`, key `updateRequired.<id>`),
  announced with `ContactUpdateRequiredEvent` when it changes and read
  through `ContactManager.isUpdateRequired`. A later HELLO with the flag
  clears it, and so do removing the contact and replacing its keys.
- **Version 3 only.** Alice offers only version 3 and Bob answers only a
  version 3 INIT. A version 2 INIT, RESP, CONFIRM or DONE is malformed and
  ignored, also when the pending root it refers to was stored as version 2,
  and a side never sends one. Both sides check CONFIRM, DONE and the
  pending-root id under the keys stored with the pending root, never under
  the version of the incoming record.

Up to 3.0.19 Alice offered version 3 only when the HELLO that triggered the
offer carried the flag, and version 2 otherwise, and Bob answered an INIT in
its own version.

**Downgrade.** The HELLO travels in an authenticated post-quantum frame
under the current root, so only a holder of the current root can remove or
add the flag. Removing it, or lowering the version of an evolution record,
gets the connection refused and never an evolution in version 2; such a
party can already run the evolution with each side (see Limits).

**Across an update.** A pending root keeps the version it was stored with.
A version 2 root stored before the update is never dropped because of its
version. It is completed when the peer's stream under it authenticates
(Bob had already made it current) or when the peer's HELLO names it with its
version 2 pending-root id, and it is replaced when a version 3 INIT names it
in `replaces`. No version 2 CONFIRM or DONE is sent for it and none is
accepted. A contact on 3.0.18 or earlier has to update to 3.0.19 or later
before the two can keep a connection.
`RootEvolutionVersionTest` checks that two current peers use version 3 only,
that a peer which greets without the flag is refused in either role and
marked, and served again once it greets with the flag, that a peer which
withholds its greeting gets no record and is closed at the deadline, that a
version lowered in transit is refused without a downgrade, that version 2
records are refused also for a version 2 pending root, that such a root is
completed by the peer's greeting or stream or replaced by a version 3 offer,
that an evolution cut at any step recovers, and on the wire that a version 3
pending root is named in the HELLO and in the `replaces` of an INIT by a MAC
under its pending-id key and not under its confirmation key.
`RootKeyStoreDatabaseTest` pins the reading of a pending row with bit 1 set
whose id key is missing or not 32 bytes long.

## Interruption and interleaving

A side proves possession of a root only after storing it, sends under a
pending root only after the peer proved possession of it, and never drops a
root the peer may hold. The states an interruption can leave, and how Alice's
dials alone (the only dials over Tor) resolve them:

| Left behind | State | Recovery |
| --- | --- | --- |
| Cut after HELLO or INIT | nothing stored | the next connection starts again |
| Bob stored, RESP lost | Bob: pending, unproved; Alice: nothing | Bob's next HELLO shows the root; Alice's INIT names it and replaces it |
| Alice stored, CONFIRM lost | Alice: pending, proved; Bob: pending | Alice dials under it and Bob's stream authentication promotes, or the HELLOs match and Bob promotes with DONE |
| Bob promoted, DONE lost | Alice: pending, proved; Bob: current | Alice dials under it; Bob answers under it; Alice promotes on his first frame |
| Alice's HELLO from a parallel connection reaches Bob between his RESP and her CONFIRM | Bob keeps the pending root | Alice's CONFIRM promotes it as usual |
| Bob's write of the pending root lost after Alice proved it (power cut, older copy restored) | Alice: pending, proved; Bob: nothing | Alice's dials under the pending root fail, she dials under the current root, sees Bob's HELLO without the root, drops it and offers again |
| Alice dialled under the current root once while Bob already promoted | Bob cannot recognise that one dial | the next dial goes out under the pending root again |

`ContactRootEvolutionTest` cuts the exchange at every step in both dialling
directions; `RootEvolutionInterleavingTest` runs the parallel-connection,
lagged-record, replay, lost-write and fallback cases with Alice-only dialling,
and random interleavings of all of them over many seeds, and checks that two
dials in a row carry data both ways and that the pair ends on one root.

## Keys out of sync

If the two sides hold roots that never match again (an older backup restored
on one side after the other side evolved past it more than 24 hours
later, or a fork of one side's database), Alice's dials are accepted and
closed without any frame authenticating. After `OUT_OF_SYNC_AFTER` (6) such
dials in a row the contact is marked out of sync (an open repair dial of
ONION_CLIENT_AUTH.md section 5 is not counted when it is refused, since a
peer that requires client authorization refuses it by design)
(`ContactConnectionKeysEvent`); the conversation shows it and the contact's
details offer to re-add the contact. Bob's side cannot attribute the refused
connections to a contact and shows the contact as offline. Alice cannot tell
diverged roots apart from other dials that end before Bob's first frame:
Bob having removed the contact while his old address still answers, which
shows the same mark (the in-app notice names both causes), or six
connections in a row lost to the network at that point, which shows it until
an evolution completes (see "Key progress"). Beside this mark each
side keeps a run of connections on which the peer authenticated but no due
renewal completed, or on which the peer's HELLO never arrived while records
were held for it; when such a connection is counted, the run raises the
not-renewing notice if it then holds six in a row, three or more with an
hour or more between the first and the one just counted, or two or more with
a day or more between the first and the one just counted. A connection on
which the HELLO never arrived, from a contact that owes one, or a due
renewal stayed outstanding never clears the out-of-sync mark, whether or not
it is counted and whether or not this side is paused. The rules, and
the connections that are not counted, are in "Renewal that does not
complete". A new link
exchange between the two re-keys the existing contact in place
(`ContactManagerImpl.rekeyContact`): the pairing root and the evolved roots
are replaced by the new root and the contact, its history and its
verification are kept. From 3.0.19 the re-key also attaches a
`ContactKeysReplacedEvent`, on which the transport layer drops what it
remembers of the contact in memory (see "What is remembered in memory per
contact" under Protocol).

**Who may re-key (from 3.0.19).** Up to 3.0.18 every completed add whose
peer turned out to be an existing contact re-keyed that contact, so a holder
of a copied identity whose contact request was accepted took over the
existing contact with its verification and history, and displaced the real
peer. From 3.0.19 a side re-keys an existing contact only when it meant to:
the user started the add from Re-add contact (a request sent from there is
marked as a reconnect, and a link pasted there pairs as a re-add), or
accepted a request marked as a reconnect after the warning it shows, or
scanned the other phone's code in person. The mark belongs to that one
pending contact (its id and creation time, `PendingContactFlags`): an add
that succeeds consumes it, a refused add removes the pending contact and
its marks with it, and so does every other removal of the pending contact
through the contact manager or the request code; a later pending contact
under the same link has another creation time and never inherits it. At the end of the pairing exchange each 3.0.19 side also
sends a `REPLACE_KEYS` record saying whether it means to re-key; a side
re-keys only if it means to and the peer did not say that it does not, and
otherwise refuses the add (`ContactExistsException`), leaves the contact's
keys as they were and shows the request as "Already a contact". Two 3.0.19
phones therefore either both re-key or both refuse. A 3.0.18 phone sends no
such record and always re-keys: against it the 3.0.19 side's own intent
decides, so a 3.0.18 phone that pairs with an existing contact without a
re-add on the 3.0.19 side ends up re-keyed while the 3.0.19 side keeps its
keys; the 3.0.19 side then sees the contact out of sync and repairs it with
Re-add contact. A copier of a contact's identity can still ask to reconnect
through a request marked as such: the receiver is warned that accepting
replaces that contact's keys and must confirm, and, as above, the displaced
real peer sees the keys out of sync. The mark clears when an evolution
completes or when the contact is re-keyed (up to 3.0.19 also when a
connection with no evolution outstanding authenticated). No automatic recovery from persisted secrets is
offered: a copier of the database holds those secrets too, so anything that
let two diverged devices re-key without a new out-of-band exchange would let
the copier back in and defeat the property this document provides.

## Renewal that does not complete

The rules of "Evolution before records" hold the records back; this section
makes a rotation that keeps failing visible. Up to 3.0.18 the only health
notice was the out-of-sync mark above, raised by dials that did not
authenticate, and any dial that authenticated cleared it. A party holding a
copied root that let every connection authenticate and cut it before RESP,
CONFIRM or DONE therefore kept the pair on the old root with nothing shown
on either side. From 3.0.19 each side keeps per contact, in the settings
table beside the other evolution state (`RootKeyStore`, keys `stalls.`,
`stalledSince.`, `notRenewing.`):

- how many connections in a row ended with an evolution outstanding. A
  connection counts when the peer's stream, or a record from it, had
  authenticated on it; no other connection to the contact was open; this
  side did not close it as redundant; and one of the following holds:
  - the peer is one that waits for evolutions (it once sent flag `0x04`, or
    the pairing recorded it) and this side was still waiting, when the
    connection ended, for the peer's HELLO or for a due evolution to
    complete;
  - the peer is not known to wait for evolutions and this side's hold for
    the peer's HELLO ran to its deadline (`EVOLUTION_DEADLINE_MS`, 30
    seconds) without a HELLO, so that the deadline closed the connection.

  The dialler counts it when its connection ends, the responder when its own
  does, so both sides count.
- when the first connection of the current run ended.

Three kinds of connection are not counted although the peer authenticated
and no HELLO arrived:

- **A connection this side closed as redundant.** When both sides dial at
  the same moment, each side keeps the connection Alice dialled and closes
  the other one as soon as a first frame shows which is which
  (`ZtpConnectionHandlerImpl.sessionLiveClosingRedundant`). When one side
  holds two connections that it dialled itself, the connection registry
  keeps the one with the higher priority and closes the other
  (`ConnectionRegistryImpl.setPriority`, through
  `SessionConnection.interruptOutgoingSession`), and that close is marked as
  redundant in the same way. The peer's stream
  authenticates on its first frame, while its HELLO leaves only after the
  first round trip, so the closed connection has usually authenticated and
  not greeted. It is not counted for any kind of peer, neither by itself nor
  when the surviving connection ends, and without a greeting it does not
  clear the out-of-sync mark. A connection the registry closes because the
  transport went inactive is closed with `forceClose`, is not marked as
  redundant and is counted like any other. A connection that ends after its
  contact was removed is not counted and stores nothing, from 3.0.19: before
  it counts a connection this side checks that the contact still exists
  (`RootKeyStore.hasContact`; a contact row that cannot be read counts as
  removed). The check and the count are separate transactions, so a
  connection that ends by itself in the same instant as the removal can
  still store its count.
- **A missing greeting from a phone not known to renew, unless the hold ran
  to its deadline.** Records are held for the HELLO of every contact that is
  known to greet, earlier releases included, and any connection can drop
  between the first frame and the HELLO that follows it. Such a drop is not
  counted for a peer that never promised to wait for evolutions; a hold that
  lasted the full 30 seconds without a greeting is. A peer that greeted
  without the flag releases the hold and is not counted, as before.
- **A missing greeting from a peer that said it is paused.** A peer that
  made a backup renews nothing for 24 hours, so in that time nothing could
  end a run of connections that drop between the first frame and the HELLO.
  When the HELLO of a peer that waits for evolutions carries flag `0x08`,
  this side remembers the time of that HELLO, per contact and in memory only.
  Until `PEER_PAUSE_MEMORY_MS` (24 hours, the length of a pause) have passed
  since the last such HELLO, a connection to that contact that ends without
  the peer's HELLO is not counted. It does not clear the out-of-sync mark
  either. A HELLO with the flag also drops the note of a connection to that
  contact that ended earlier beside another one (below), so a connection
  that ended before its HELLO, before this side knew of the pause, beside
  the connection on which the peer then says it is paused is not counted
  when that one ends. A HELLO without the flag, an offer from the peer, a
  completed evolution, removing the contact or replacing its keys ends this
  at once. So does a clock that reads earlier,
  when a connection to the contact ends, than it did at that HELLO or at the
  end of the previous connection to the contact. A connection on which the
  HELLO arrived is judged by that HELLO, as before. Because the time is not
  stored, such endings are counted again after a restart of this phone,
  until the next HELLO with the flag arrives. What is remembered is one
  entry per contact. A HELLO from any contact drops the entries of the
  other contacts whose 24 hours are over, judged by their age only; the
  clock rule above is applied only at the end of a connection to the
  contact itself, which drops its entry when it has run out by either
  rule.

The contact is marked as not renewing (`ContactKeyRenewalEvent`) when a
connection is counted and the run, that connection included, then meets any
of three rules:

1. six in a row: the run holds `NOT_RENEWING_AFTER_CONNECTIONS` (6)
   connections;
2. three with an hour or more between the first and the third or a later
   one: the run holds at least `NOT_RENEWING_AFTER_MS_MIN_CONNECTIONS` (3)
   connections and `NOT_RENEWING_AFTER_MS` (one hour) or more lies between
   the end of the first one and the end of the one just counted;
3. two with a day or more between the first and the second or a later one:
   the run holds at least `NOT_RENEWING_AFTER_LONG_MS_MIN_CONNECTIONS` (2)
   connections and `NOT_RENEWING_AFTER_LONG_MS` (24 hours) or more lies
   between the end of the first one and the end of the one just counted.

One stalled connection can be a dropped network; two stalled connections a
day apart with no renewal between them are a pattern, since a pair that is
online together renews within seconds, so the third rule covers a contact
that connects rarely and is cut each time. The rules are evaluated only when
a stalled connection is counted. Time that passes raises nothing, and
nothing is evaluated when a connection starts or while it is open: a run
that is old enough for the hour or the day rule waits for the next
connection, and if that connection renews, the run is cleared and no notice
appears. Three drops within a minute followed by a quiet hour therefore show
nothing until a fourth connection stalls, and two drops at the same time
followed by a quiet day show nothing until a third connection stalls. A peer
that is paused after a backup says so in its HELLO, which releases the hold:
a connection on which that HELLO arrived is not counted and raises nothing.
For 24 hours after the last such HELLO, the length of the pause, a
connection to that contact that ends before its HELLO arrives is not counted
either (the third kind above). That time is kept in memory, so after a
restart of this phone such endings count again until the next HELLO.
The time for which a peer's pause was remembered does not count toward the
hour and the day rule: when the remembered pause ends with a HELLO without
the flag or an offer from the peer, and when a connection is counted while
a pause is remembered or as the first one after a pause ran out, a run that
is not empty keeps its count and takes that moment as the end of its first
connection. A notice the run raised before the pause stays, the six in a
row rule counts through a pause, and a pause this side did not learn from a
HELLO since its last restart, its own pause included, is not taken off.
Once the contact is marked, the conversation and the contact's
details say that the encryption is not being refreshed, that a weak or
blocked network is the usual cause and to check the connection, and, if the
notice stays, to meet and scan each other's code or exchange links again. The run and the mark
are cleared only by a
completed evolution with the contact (`RootKeyStore.renewed`, which also
clears the out-of-sync mark, since a completed evolution proves that the peer
holds the root), by re-keying the contact or by removing it, so a contact
whose renewals complete never reaches any of the rules. A connection on
which nothing from the peer authenticated is not counted; the six-dial rule
above covers it on the dialling side. A connection that ends with an
evolution outstanding while another connection to the contact is open is
noted and counted once when the last of those connections ends, whatever its
own state, unless an evolution completed or the peer said that it is paused
in between, so a group of overlapping connections counts at most once; a
connection closed twice counts once. If the stored run cannot be read the
connection is not counted. A clock that jumps forward between two stalled
connections brings the notice forward; a clock that went back starts the run
again.

The out-of-sync mark is no longer cleared by a dial that merely
authenticated. From 3.0.20 it clears only when an evolution completes, when
the contact is re-keyed or when it is removed; no connection that completes
no evolution clears it, whether the peer greeted, said it is paused, owed no
greeting or had no evolution due (up to 3.0.19 such a connection with the
peer's HELLO, or with a contact that owed none, cleared it). A side whose
evolutions are paused therefore keeps the mark until the first evolution
after the pause. Ordinary records can therefore not paper over a stalled
rotation on either side. The run of failed dials that raises the mark is
still ended by a dial that authenticates, so the mark is not raised by
failures spread over authenticated connections; the run of stalled
connections covers those.

What this does not give: six connections in a row, or three with an hour or
more between the first and the third or a later one, or two with a day or
more between the first and the second or a later one, of a network that cuts
every connection between the first frame and the DONE show the notice too;
the notice names that cause and goes away at the next completed evolution.
Between two sides that wait for evolutions a connection that authenticated
and ended before the HELLO arrived is counted whatever ended it, the other
side's close of a redundant connection included, unless this side closed it
as redundant or the peer said within the last 24 hours that it is paused.
For those 24 hours a party that cuts every connection to that peer before
its HELLO is not counted. The peer's own pause began before that HELLO and
can end sooner, so the count can resume up to 24 hours after the pause is
over; no record is sent on a connection without the greeting, and the count
resumes with the first HELLO without the flag, with an offer from the peer
or when the 24 hours are over. A clock set
back by less than the time that has passed since that HELLO, or since the
end of the previous connection to the contact, is not noticed and lengthens
the 24 hours by that much.
From 3.0.20 a peer on 3.0.15 to 3.0.18 is refused at its HELLO (see
"Version negotiation"), so what follows in this paragraph describes 3.0.19.
With a peer on 3.0.15 to 3.0.18, which cannot say that it is
paused, no run is kept for a due evolution that did not complete and an
authenticated connection on which its HELLO arrived still clears the
out-of-sync mark, as before, so that part of the notice needs both sides on
3.0.19. Toward such a peer, and toward any contact not yet known to wait for
evolutions, a missing HELLO is counted only when this side's hold ran to its
deadline: a party that lets such a connection authenticate, withholds the
HELLO and cuts the connection before the 30 seconds are over is not counted.
No record is sent on such a connection, the out-of-sync mark is not cleared
by it, and the contact shows as not reached. A party holding the root and
active on the connection can run the evolution with each side, as before,
and causes no notice.
`RootEvolutionStallWarningTest` runs the stalled connections against the
real connection code on both sides, the hour and the day bounds counted at
the stalled connection that reaches them, a run that is old enough and
raises nothing when a connection starts or renews, a paused peer and a
not-due connection that leave the out-of-sync mark, an earlier release, a withheld greeting that is counted
at the deadline and not before for a peer not known to renew, a connection
this side closed as redundant for both kinds of peer, the lower of two
dials closed by the connection registry, a peer whose pause is remembered
over connections that end before its greeting (for the length of a pause,
until a greeting without the flag, and not past a clock that went back), a
connection that ended beside the one on which the peer says it is paused,
the time of a remembered pause left out of the day between two stalls, a
paused side that keeps the out-of-sync mark also on the greeting, an
offer from the peer that ends a remembered pause, a connection closed
because its contact was removed that is not counted, two such connections
that leave nothing for a contact added later, and the
unauthenticated and parallel cases; `RootEvolutionDeadlineTest`,
`RootEvolutionManagerTest` (also that a greeting from one contact leaves
another contact's remembered pause alone and that forgetting a contact
drops its state and no other contact's) and `RootKeyStoreDatabaseTest` (also
that a connection ending after its contact was removed stores nothing) cover
the deadline, the counting and the stored state;
`ZtpSessionProviderContactStateTest` checks that removal and re-key reach
the transport layer and that loaded root keys are cleared when a contact
cannot be registered.

## Key progress

From 3.0.20 every key health notice is derived from one state kept per
contact in the settings table beside the other evolution state
(`KeyProgress`, read and written through `RootKeyStore`; no schema change).
It holds:

- the time and epoch of the last completed evolution (`evolvedAt.`,
  `evolvedEpoch.`);
- when a pending root was first stored at the current epoch, the epoch it is
  for, and how many connections ended after the one that stored it while it
  stayed pending, and when the first of them ended (`pendingSince.`,
  `pendingEpoch.`, `pendingConnections.`, `pendingCountedSince.`); a pending
  root that is replaced or dropped at the same epoch keeps the time of the
  first;
- how many connections ended while an evolution was due and none completed
  since the last completed evolution, and when the first of them ended
  (`unrenewed.`, `unrenewedSince.`);
- the run of stalled connections of "Renewal that does not complete"
  (`stalls.`, `stalledSince.`);
- for the Mode 3-Full ratchet (ZWF-MODE3FULL.md): when the peer last moved
  to a newer key pair of this side, which completes a step for the frames
  this side receives (`ratchetAckedAt.`); when this side last started to
  encapsulate to a newer key of the peer, which completes a step for the
  frames it sends (`ratchetAdoptedAt.`); how many frames this side accepted
  under an older key pair of its own, or before the peer used any, since the
  peer last moved to a newer one, and when the first of them arrived
  (`ratchetUnacked.`, `ratchetUnackedSince.`); and a run of connections that
  ended with this side's newest step unanswered (`ratchetStalls.`,
  `ratchetStalledSince.`);
- three marks: out of sync, not renewing (`notRenewing.`) and renewed one
  way (`ratchetStalled.`);
- a generation (`progressGeneration.`) that re-keying or removing the contact
  moves on.

A connection adds to the root counters only if the peer's stream or a record
from it authenticated on it, this side did not close it as redundant, did
not refuse the peer's version, waits for evolutions itself, and neither
side was paused (this side at the start of the connection or at its end, the
peer by its HELLO or by a pause remembered from one). It adds to
`unrenewed.` only if an evolution was due when it ended. The ratchet
figures are taken from every connection on which the peer authenticated,
paused or not, as long as the contact still exists. The ratchet is
observed at the connection (`ZwfDuplexConnection`), which after every frame
that authenticated compares the key pair the peer last used with the one it
used before and with this side's newest, and after every frame it sends
compares the peer's key with the one it last used; it also counts the frames
it sent while the peer had not yet moved to this side's newest key pair, and
the frames accepted in a row under one older key pair. The ratchet's own
cryptography is unchanged. The per-connection figures are stored when the
connection ends; a connection cut by a crash of the app stores nothing. A
connection reads the generation when it starts, and every write of the
state (when a root is stored as pending and when the connection ends) is one
transaction that checks that the contact still exists and that the
generation is unchanged; otherwise it writes nothing, so a connection opened
before a re-key or a removal cannot add to the new record or leave figures
of a removed contact behind.

Thresholds, as named constants in `KeyProgress`. Besides the three rules of
"Renewal that does not complete", the not-renewing mark is raised when a
connection ends and

4. a pending root has stayed pending while further counted connections
   ended, by the same three rules as "Renewal that does not complete" (six
   of them, three with an hour or more between the end of the first and now,
   or two with a day or more), not counting the connection that first
   stored it: any connection on which both sides take part completes a
   stored root within a round trip, and the root a party that cuts the
   exchange after RESP leaves behind is exactly such a root, while a single
   cut exchange followed by one dropped reconnect is not enough;
5. `UNRENEWED_AFTER_CONNECTIONS` (12) counted connections ended with an
   evolution due since the last completed one, or
   `UNRENEWED_AFTER_LONG_MS_MIN_CONNECTIONS` (4) of them with
   `UNRENEWED_AFTER_LONG_MS` (48 hours) or more between the end of the first
   and now. This rule ignores the exceptions of "Renewal that does not
   complete" (a greeting withheld from a peer not known to wait, connections
   ending beside another), so it bounds how long a pair can keep using one
   root while it keeps connecting. 48 hours is longer than a pause after a
   backup on each side in turn; twelve due connections without one completed
   evolution do not happen on a network that works at all.

The renewed-one-way mark is raised when a connection ends and

6. the connection ended stalled: it accepted the most frames in a row under
   one older key pair that the old-key limit of ZWF-MODE3FULL.md allows
   (`MODE3_FULL_MAX_RECV_FRAMES_PER_KEY_PAIR`, 128), or it ended with at
   least `RATCHET_STALE_FRAMES` (64, half of that limit) frames accepted
   under an older key pair since the peer last moved to a newer one, the
   last of them `RATCHET_STALE_GRACE_MS` (30 seconds) or more after the
   first, and by then this side had sent at least
   `RATCHET_STALE_MIN_FRAMES_SENT` (16, one rotation interval) frames since
   the peer last moved; such connections are counted in a run, and the mark
   is raised when the run holds
   `RATCHET_STALLED_AFTER_CONNECTIONS` (3), or
   `RATCHET_STALLED_AFTER_MS_MIN_CONNECTIONS` (2) with
   `RATCHET_STALLED_AFTER_MS` (one hour) or more between the end of the
   first and now; or
7. `RATCHET_STALLED_AFTER_FRAMES` (512) frames have been accepted under an
   older key pair since the peer last moved to a newer one, across
   connections.

In normal traffic a key pair carries about 16 to 30 frames of the peer and
the peer moves on within a round trip of the advertisement. Frames that are
only in flight when this side rotates (a bulk transfer over a slow path, or
a connection that drops soon after a rotation) can still number 64 or more,
but they stop within a round trip; the 30 seconds and the 16 frames sent
without an answer keep them from counting. A party that holds back this
side's frames while letting the peer's through is still caught: either the
peer's frames reach the old-key limit, which counts at once without the
grace, or the connection is cut earlier with no step answered, and those
frames add to rule 7, which has no grace.

Only completed progress clears a mark. The out-of-sync and not-renewing
marks, the stalled run and the root counters are cleared by a completed
evolution (`RootEvolutionManager.evolved`), by re-keying the contact and by
removing it. The renewed-one-way mark and its run are cleared by a
connection on which the peer moved to a newer key pair of this side and that
did not end with 64 or more frames under an older key pair since the peer's
last move, and by re-keying or removing the contact; a connection on which
the peer never moved, however long it authenticated, clears nothing. A
connection that completes no step never clears or resets anything: it can
only add to the counters. The conversation shows the mark with the highest
priority (out of sync, then not renewing, then renewed one way) through
`ContactManager.getKeyHealth`; the texts say that a weak or blocked network
is the usual cause, to check the connection, and, if the notice stays, to
meet and scan each other's code or exchange links again. While evolutions are
paused on this side after a backup, or for a peer not known to evolve, the
out-of-sync mark stays but is shown as `CONNECTIONS_REFUSED`: some
connections were refused and the encryption cannot be refreshed at the
moment, so the chat can go on while messages arrive, and the contact should
be re-added if they stop.
`KeyProgressTest` raises the not-renewing mark by count and by time for a
root that stays pending (not counting the storing connection) and for due
connections without a completed evolution, shows that authenticated
connections without progress never clear it and that a completed evolution
does, raises the renewed-one-way mark for a ratchet whose steps go
unanswered, by count, by time, by frames and at the old-key limit, does not
count frames in flight at a rotation, clears it only on a step the peer
answers, ignores writes of a connection opened before a re-key or a
removal, shows the refused variant while paused or for a peer not known to
evolve, and keeps the state across a restart of the database;
`Mode3FullProgressSignalTest` checks on two connected `ZwfDuplexConnection`s
that a side whose frames are dropped sees no answered step while the other
side's frames keep arriving, and that the old-key limit is reported on the
last frame it lets through.

## Compatibility

- **Android 3.0.19** sets flag `0x02` in every HELLO and runs version 3
  with a 3.0.20 peer.
- **Android 3.0.15 to 3.0.18** run version 2 and never set HELLO flag
  `0x02`. From 3.0.20 their HELLO is refused: the contact is marked as
  needing an update, each connection is closed after their HELLO, and no
  record flows either way until they update. Up to 3.0.19 a peer evolved
  with them in version 2.
- **Android 3.0.14 and earlier** drop ZMM records of unknown type
  (`ZmmDbRecordSink` delivers only `TYPE_SYNC`) and never send HELLO. From
  3.0.20 no record flows to or from them and each connection is closed after
  30 seconds, so the contact shows as not reached; it is not marked as
  needing an update, because no greeting arrives that could say so. Up to
  3.0.19 such a contact kept its pairing root and exchanged records as
  before.
- **iOS** does not implement root evolution and sends no HELLO, so from
  3.0.20 an Android phone exchanges no record with an iOS contact, as with
  3.0.14 above. An iOS port that wants to talk to Android 3.0.20 needs this
  document: a HELLO with flag `0x02` on every connection before any user
  record, and version 3 evolutions; flag `0x04` and the rules of "Evolution
  before records" let it be served without waiting for the greeting. The
  desktop branch has no root evolution either and is in the same position.
- **Downgrade.** An Android build older than this one would read only the
  pairing root and could not reach a contact whose root has evolved. Android
  does not install older versions over newer ones, and the database schema
  version refuses older code. A backup made by 3.0.19 and restored into
  3.0.15 to 3.0.18 (possible while the schema version is the same) would
  also misread a version 3 pending root: those releases treat the pending
  row as unproved and check its id under a key derived from the root, so an
  evolution that was in flight when the backup was made does not complete,
  and if the other phone had already moved to the new root the contact shows
  as out of sync until it is re-added. The backup format carries no app
  version, so this is documented rather than refused; restore a backup with
  the same or a newer app.

## Backups and account transfer

A copy of the account (a backup file or a direct transfer) holds the roots of
the moment it was made. It connects to a contact only while that contact's
root has not evolved past the copy, so restoring an old backup reaches the
contacts talked to since only after re-adding them. This is the same
capability a copier of the database has, and the property root evolution
provides depends on it. To keep the documented "move to a new phone" flow
working, making a copy pauses new evolutions on the device for 24 hours
(`AccountBackupManager.ROOT_EVOLUTION_PAUSE_MS`; seven days up to 3.0.18, a
time during which every root the copy holds stayed valid); no root changes
at all from
the start of the copy until the pause is written, and the pause is written
only once the copy has been saved or sent, so the copy does not carry it and
the new phone evolves its roots at once, after which the old phone, and any
older copy, can no longer connect. A copy that fails or is cancelled before it
is saved or sent writes no pause and leaves an earlier pause as it was. The
pause stops new offers and answers only: an evolution both sides already hold
a root for may still complete, and the copy holds that root too. The export
and import screens say what a late restore means.

## Limits

- An evolution protects against a party that copied a root and is **passive**
  during the evolution. A party holding the current root and active during
  the evolution can run it with each side and keep a position in the middle,
  as with any post-compromise scheme; it can also complete an evolution with
  one side before the legitimate peer does and displace that peer, which the
  peer then sees as keys out of sync.
- Until the first evolution with a contact, and with peers that do not
  evolve, the root is the pairing root and is never replaced.
- Between two 3.0.19 sides a copied root stops working at the first
  connection that is made ten minutes or more after the last evolution, or
  within an hour and 30 seconds on a connection that stays open, because a
  side sends no record before that evolution has completed for it. This
  holds against a party that withholds or delays traffic. A party that
  withholds everything keeps the copy valid for as long as it also keeps the
  pair from talking.
- Each side is held on its own. When one side has completed and the last
  record to the other is withheld, the first side's records can still flow
  on a second connection that was open in parallel, until the other side
  completes or its deadline closes that connection; a parallel connection
  that was opened before the evolution was due falls under the one hour
  rule.
- Every 3.0.19 and later side sets flag `0x04`, so from 3.0.20 the rules of
  "Evolution before records" apply to every contact that can still connect.
  Toward a peer whose HELLO carries flag `0x02` but not `0x04`, which no
  release sends, an evolution is only attempted, and records flow once its
  HELLO has arrived whether or not the evolution completes.
- A contact that sends no HELLO at all (3.0.14 and earlier, iOS, or a party
  that withholds every greeting) gets no record and is shown as not
  reached, not as needing an update.
- A holder of the root who is active on the connection, not only
  withholding, is outside these rules as before. Such a party can also make
  a side believe that a contact waits for evolutions, which then serves that
  contact without waiting for its greeting, or send a HELLO without flag
  `0x02` in the contact's name, which marks the contact as needing an
  update until the contact's next greeting with the flag. Removing a
  contact, or re-adding it in a way that replaces its keys, resets what is
  remembered about it.
- A path on which one direction takes longer than a few seconds can miss
  the 30 second limits and is then retried, where 3.0.18 delivered slowly.
- A pair whose connections authenticate but never complete a due evolution
  is shown as not renewing after six such connections in a row, after three
  of them with an hour or more between the first and the third or a later
  one, or after two of them with a day or more between the first and the
  second or a later one, not before, and only when such a connection is
  counted; until then the only sign is that records do not flow. Toward a
  peer that does not wait for evolutions and whose greeting arrives there is
  no sign at all: its records flow whether or not the evolution completes,
  and no run is kept.
- A paused side keeps its roots for 24 hours after a copy of the account is
  made, and each new copy starts that time again. Someone who can make a
  backup on the device already holds everything on it.
- A database error while the pause is read is treated as paused. A
  database error while reading whether a peer waits for evolutions, or
  whether it has greeted before, is treated as yes, so records are held;
  for the greeting of "Version negotiation" the same error is treated as
  not recorded, so the greeting is required.
- If a network cuts more evolutions within ten minutes than the responder
  answers (`MAX_ANSWERS_PER_INTERVAL`), records wait until that window has
  passed.
