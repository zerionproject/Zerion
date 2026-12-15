# Formal models (Tamarin)

This folder holds symbolic models of three Zerion protocols for the
[Tamarin prover](https://tamarin-prover.com). They were written from the code
of `zerion-core` on the 3.0.20 development line and checked against the
protocol documents. A model says something only about the lemmas listed
below, under the assumptions listed below. It does not say that Zerion, or
any of these protocols, is secure in general.

| File | Protocol | Code | Spec |
| --- | --- | --- | --- |
| `tamarin/pairing_handshake.spthy` | Link pairing handshake, minor version 5, with the contact exchange tag | `core/contact/HandshakeManagerImpl`, `HandshakeCryptoImpl`, `HandshakeConstants`, `ContactExchangeManagerImpl`, `core/crypto/HybridKeyAgreement` | [PAIRING-HANDSHAKE.md](../docs/protocol/PAIRING-HANDSHAKE.md), whitepaper section 4 |
| `tamarin/root_evolution.spthy` | Contact root evolution, record version 3 | `transport/RootEvolution`, `RootEvolutionCrypto`, `RootKeyStore` | [ZWF-ROOT-EVOLUTION.md](../docs/protocol/ZWF-ROOT-EVOLUTION.md), whitepaper section 6.4 |
| `tamarin/mode3full_ratchet.spthy` | Mode 3-Full ratchet, ML-KEM step only | `core/crypto/pcs/Mode3FullRatchetImpl`, `crypto/ZwfMode3FullStreamEncrypter`, `PcsHeaderCodec` | [ZWF-MODE3FULL.md](../docs/protocol/ZWF-MODE3FULL.md), whitepaper section 6 |

## Status: no lemma has been run yet

**None of the lemmas below has been checked by Tamarin.** The models were
written in a session where Tamarin could not be installed under the rules
of that session: Ubuntu 24.04 (the WSL distribution used) has no
`tamarin-prover` package, Debian has none either, and building Tamarin from
source was not permitted there. Maude 3.2 and Graphviz 2.43.0 were
installed from the Ubuntu archive. So the files have not been parsed or
checked for wellformedness yet, and every result in the tables below reads
"not run". The column "expected" gives what a hand analysis of the model
predicts, so that whoever runs the proofs can see at once where Tamarin
disagrees with it. An expectation is not a result.

## How to install and run

Tamarin 1.12.0 (tag `1.12.0` of `github.com/tamarin-prover/tamarin-prover`)
is the version the files target. The lemma `root_never_inside_a_sent_message`
uses the subterm operator `<<`, which needs Tamarin 1.8.0 or later. Ways to
get it:

- Build from source: `git clone --branch 1.12.0` the repository, then
  `stack install` (the project ships `stack.yaml`, resolver `lts-22.44`) or
  `cabal install` with a `cabal.project` that lists `.` and the six
  packages under `lib/`.
- Homebrew (`brew install tamarin-prover/tap/tamarin-prover`) or Nix
  (`nixpkgs.tamarin-prover`), which also bring a matching Maude.

Tamarin 1.12.0 accepts Maude 2.7.1, 3.0, 3.1, 3.2.1, 3.2.2, 3.3, 3.3.1, 3.4,
3.5 and 3.5.1. Ubuntu 24.04 ships Maude 3.2, which is not on that list:
Tamarin then prints a warning and runs. Prefer Maude 3.2.1 or later if
results look odd.

Commands, from the repository root:

```
tamarin-prover formal/tamarin/pairing_handshake.spthy
tamarin-prover --prove formal/tamarin/pairing_handshake.spthy
tamarin-prover --prove=session_key_secrecy formal/tamarin/pairing_handshake.spthy
timeout 1800 tamarin-prover --prove=post_compromise_security_bob formal/tamarin/root_evolution.spthy
tamarin-prover interactive formal/tamarin/
```

The first command only parses the file and runs the wellformedness checks;
run it first after every change. Give each lemma its own run with a time
limit (30 minutes is the limit used in the tables). From WSL, the files are
under `/mnt/c/...`.

## Modelling choices shared by all three models

- **Perfect primitives.** Hashes, KDFs and MACs are free function symbols:
  one-way, collision free, and a MAC can only be made with its key. `senc`
  is authenticated encryption: a party that matches `senc(m, k)` accepts
  only a term made with `k`. X25519 is Tamarin's Diffie-Hellman theory.
  ML-KEM-768 is an IND-CCA key encapsulation: `encaps(k, kempk(dk))` with the
  equation `decaps(encaps(k, kempk(dk)), dk) = k`. A ciphertext that was not
  made for `dk` decapsulates to a term nobody can compute without `dk`,
  which matches the implicit rejection of ML-KEM. KEM binding properties
  (re-encapsulation, key or ciphertext collisions) are not modelled.
- **Labels.** Every distinct label of the code is a distinct constant in the
  model. Length prefixes and byte encodings are not modelled; they are what
  makes the labelled inputs unambiguous, which the free symbols assume.
- **Primitive breaks.** "X25519 broken" is a rule that hands every honest
  X25519 private exponent to the attacker (action `BrokeDH`); "ML-KEM broken"
  hands over every honest ML-KEM decapsulation key (`BrokeKEM`). A lemma
  that excludes only one of them states security against an attacker that
  can break the other one, at any time, also after the run.
- **Left out everywhere:** legacy versions and their fallbacks (handshake
  minor versions 2 to 4, root evolution record version 2, the 3.0.19
  negotiation), Tor and the rendezvous, timing, deadlines, rate limits, the
  pause after a backup, the stall counters and notices, the database and
  its transactions, persistence and crash recovery, implementation bugs,
  side channels, memory wiping, and the user interface. A result about a
  model says nothing about the Java code beyond the steps the model mirrors.

## 1. Pairing handshake (`pairing_handshake.spthy`)

What is modelled. Each party has one static hybrid key (X25519 and ML-KEM).
Its link carries the commitment `h(<'commit', XS, KS>)` and the X25519 half
in clear; a link reaches the other party over an authentic out-of-band
channel (`Deliver_Link_Out_Of_Band`) and is also public. The run follows
`performHybridHandshake`: static keys (Alice first), each checked against
the commitment and the rendezvous key; minor version and ephemeral keys
(Alice first); Alice's encapsulations to Bob's ephemeral and static ML-KEM
keys; Bob's encapsulation to Alice's static ML-KEM key; the handshake
secret

```
K = h('hybrid_master_key_kci_v4', DH(sA,sB), DH(eA,eB), DH(sA,eB), DH(eA,sB),
      ssE, ssToAlice, ssToBob, transcript)
```

with the transcript of both static and ephemeral keys, the three
ciphertexts and both minor versions; the three separated keys
`kdf('confirmation_key_v5', K)`, `kdf('exchange_key_v5', K)` and
`kdf('root_key_v5', K)`; the two proofs of ownership and the two Mode 3
capability MACs under the confirmation key; and one contact record per side,
encrypted under the header key of its role (derived from the exchange key)
and carrying the tag under the exchange key over the role, the author, the
sender's static ML-KEM key and the session id. A party accepts after the
peer's contact record. The peer's minor version is accepted whatever its
value (the code accepts 5 and above), and both values go into `K`, so the
agreement lemmas also cover the minor versions.

Abstractions in this model:

- Roles are not derived from the order of the commitments; a party may run
  either role. This gives the attacker more runs than the code allows.
- The code orders the two static-ephemeral terms and the two static keys in
  `K` by the byte order of the static keys, and the rest in role order. The
  model uses role order throughout. Both sides compute the same order in
  either case.
- One static key per party; the code can bind a pending contact to a
  snapshot of an earlier key pair. The link's rendezvous X25519 key is only
  checked, the rendezvous itself is not modelled.
- The contact record carries the author as a name; the ML-DSA key, the
  transport properties and the timestamp are left out of the tag. The
  signed form of the contact record (Re-add, in person) and the
  `REPLACE_KEYS` record are not modelled.
- The nearby key agreement (BQP version 5) is not modelled.

Lemmas. `RevStatic(P)` reveals both halves of P's static key; `RevRoot`
reveals a session's root; `RevHs` reveals its confirmation and exchange
keys.

| Lemma | Meaning | Expected | Result |
| --- | --- | --- | --- |
| `executable` | Alice and Bob can complete a run and agree on transcript and root with no reveal or break. | verified | not run |
| `session_key_secrecy` | The root of an accepted run is secret unless the peer's static key was revealed before acceptance, that root itself was revealed, or both X25519 and ML-KEM are broken. | verified | not run |
| `forward_secrecy` | Revealing both static keys after acceptance leaves the root secret, unless both primitives are broken. | verified | not run |
| `injective_agreement_alice` | When Alice accepts, Bob ran with her on the same transcript (both static keys, ephemeral keys, ciphertexts, minor versions) and the same root, and no other acceptance of Alice shares it; unless a static key was revealed before, or both primitives were broken before. | verified | not run |
| `injective_agreement_bob` | The same for Bob. | verified | not run |
| `kci_resistance_alice` | With Alice's own static key revealed, an attacker still cannot make Alice accept Bob's identity without Bob's participation, unless Bob's static key was revealed or both primitives broken before. | verified | not run |
| `kci_resistance_bob` | The same with Bob as the victim. | verified | not run |
| `secrecy_if_only_x25519_broken` | Root secrecy when every X25519 key is broken and ML-KEM is not. | verified | not run |
| `secrecy_if_only_mlkem_broken` | Root secrecy when every ML-KEM key is broken and X25519 is not. | verified | not run |
| `agreement_alice_if_only_x25519_broken`, `agreement_alice_if_only_mlkem_broken`, `agreement_bob_if_only_x25519_broken`, `agreement_bob_if_only_mlkem_broken` | Non-injective agreement for each role with one primitive broken. | verified | not run |
| `root_secret_when_handshake_keys_leak` | Revealing the confirmation key and the exchange key of a run leaves its root secret: the root is independent of every key used during the run. | verified | not run |
| `root_never_inside_a_sent_message` | The root is never a message or a subterm of a message that either party sends during the handshake or the contact exchange. | verified | not run |

Why the expectations hold, in short: `K` contains `DH(eA,sB)` and the
encapsulation to Bob's static ML-KEM key, so a party without Bob's static
private keys cannot compute it even when it holds Alice's (key-compromise
impersonation); `DH(eA,eB)` and the encapsulation to Bob's ephemeral
ML-KEM key give forward secrecy; and each of the two primitives alone
reaches every property, because each property is carried by both a DH term
and a KEM term.

## 2. Root evolution (`root_evolution.spthy`)

What is modelled. A pair starts at epoch `'e0'` with a fresh root; epochs
are terms `inc(e)`. Alice offers (INIT with a fresh X25519 key and a fresh
ML-KEM encapsulation key) only from her current state, so she holds no
pending root and no other offer. Bob answers from his current state or by
replacing an unproved pending root, stores the new root as pending and
sends RESP with his confirmation. Alice checks it, stores the root as
pending and proved, and sends CONFIRM. Bob promotes on CONFIRM and sends
DONE, or promotes on a frame of Alice's under the pending root. Alice
promotes on DONE or on a frame of Bob's under the new root. Alice may
abandon an offer and may drop her pending root. The key schedule is the
version 3 one of `RootEvolutionCrypto.evolve`:

```
chain(e)    = kdf('epoch_chain', <root(e), e>)
dh          = h('root_evolve_dh', X25519(own, peer), x25519_A, x25519_B)
transcript  = h('root_evolve_transcript', '3', e, x25519_A, ek_A, x25519_B, ct)
root(e+1)   = kdf('root_evolve', <chain(e), inc(e), ss, dh, transcript>)
confirm(e+1)= kdf('root_evolve_confirm_key_v3', <same material>)
```

The four records travel inside the connection of epoch `e`, modelled as
authenticated encryption under the direction key `kdf('dir_a' or 'dir_b',
kdf('transport', <root(e), e>))`. Reveals: any root of any epoch at any
time (`Reveal_Root`, which also covers roots the code has deleted), and the
pending root together with its confirmation key from either side's pending
state.

Abstractions in this model:

- HELLO, the pending-root id and its key, `replaces`, the identity records,
  flags and version negotiation are not modelled. Bob replaces an unproved
  pending root on any INIT, and Alice may drop her pending root at any
  time; both give the attacker more than the code does.
- Parallel connections, the dial fallback between pending and current root,
  lost database writes, the rate limit, the ten minute and one hour rules,
  deadlines and pauses are not modelled.
- The code uses the root itself as the transport root of epoch 0; the model
  uses `kdf('transport', ...)` at every epoch. In both cases the direction
  keys are KDF outputs of the root and the root is not sent.
- The Mode 3-Full frames that carry the records are reduced to one
  authenticated encryption per direction and epoch.

Lemmas.

| Lemma | Meaning | Expected | Result |
| --- | --- | --- | --- |
| `executable` | Both sides promote the same new root with no reveal or break. | verified | not run |
| `executable_two_epochs` | Two evolutions in a row complete. | verified | not run |
| `executable_recovery_after_lost_resp` | Bob stores a root whose RESP never reaches Alice; Alice offers again, Bob replaces the root and both promote the second one. | verified | not run |
| `post_compromise_security_bob` | If the INIT Bob answered is the one Alice sent, the root Bob derives is secret, even when the root of epoch `e` is known to the attacker at any time, unless that new root itself is revealed or both X25519 and ML-KEM are broken. | verified | not run |
| `post_compromise_security_alice` | If the RESP Alice accepts is the one Bob sent for her INIT, the root Alice derives is secret under the same conditions. | verified | not run |
| `agreement_alice_pending` | When Alice stores a pending root, Bob stored the same root for the same epoch and old root before, unless the attacker knew the old root before. | verified | not run |
| `agreement_bob_promotes` | When Bob promotes, Alice stored the same root before, unless the attacker knew the old root or the new root before. | verified | not run |
| `agreement_alice_promotes` | When Alice promotes, Bob promoted the same root at the same epoch before, unless the attacker knew the old root or the new root before. | verified | not run |
| `limit_active_holder_of_root_keeps_position` | An attacker that holds the root of epoch `e` and is active makes Bob promote a root it knows, which Alice never stored. This is the documented limit (Limits, first point). | verified (an attack trace exists) | not run |
| `stall_is_possible` | Bob can be left with a pending root that is neither promoted nor known to Alice. | verified (a trace exists) | not run |

The two post-compromise lemmas are stronger than "the root at e is revealed
and one evolution then completes without the attacker being active": they
put no condition on when the old root is revealed and do not need the
evolution to complete; "not active" is expressed as "the values Bob
received are the ones Alice sent" (and for Alice also the reverse). The
agreement lemmas show what the version 3 key separation gives: a revealed
pending root does not let the attacker forge CONFIRM or DONE, because those
are under the confirmation key and inside the old root's connection.
Revealing Bob's pending root does let the attacker make Bob promote it by a
frame under that root, which is why `K(rn)` is an exception of
`agreement_bob_promotes`; the root Bob promotes is still the one he derived.

**The stall.** Tamarin proves properties of every finite trace; a trace in
which the attacker drops RESP, CONFIRM or DONE, or every message, is always
one of them. No lemma can state that an evolution completes, and
`stall_is_possible` only makes the point explicit. The protection against a
holder of a copied root who withholds traffic is outside the model: records
are held until a due evolution has completed (Evolution before records), so
withholding the evolution withholds the conversation, and a run of stalled
connections raises the "not renewing" notice (Renewal that does not
complete). The bounds of that notice (six connections, three over an hour,
two over a day) are not modelled.

## 3. Mode 3-Full ratchet (`mode3full_ratchet.spthy`)

What is modelled. One direction of one connection: the sender's stream
chain and the receiver's decapsulation key pairs. The chain starts at
`kdf('stream_chain', <root, nonce>)` with the nonce sent in the stream
header. Before the sender knows a receiver key it sends cover frames (chain
advances, no ML-KEM secret). After it learns one, each frame takes
`mkc = kdf('message_key', ck)` and `ckn = kdf('chain_key', ck)`, encapsulates
a fresh secret to the receiver's current key, seals the header (ciphertext
and key id) under `mkc` and the body under
`kdf('hybrid_message_key', <mkc, ss>)`, and moves the chain to
`kdf('chain_key_pq', <ckn, ss>)`, as `ZwfMode3FullStreamEncrypter.writeFrame`
does with `deriveHybridMessageKey` and `mixPqSecretIntoChainKey`. The
receiver creates key pairs at any time (rotation), advertises them under a
header key derived from the connection root, keeps all of them, and finds
the one a frame names by its key id. Reveals: the connection root, either
side's current chain key, and any receiver decapsulation key.

Abstractions in this model:

- One direction. The code runs one chain per direction, and the
  advertisements travel in the headers of the other direction's frames,
  sealed under that chain. The model authenticates advertisements with a key
  derived from the connection root instead. The lemmas that matter for
  healing do not rely on this channel: they assume the key used is one the
  receiver created, which is the assumption of the spec ("the attacker only
  observes after the copy").
- Rotation timing (16 frames sent or received), the retention bound of 32
  key pairs, the limit of 128 frames per key pair, message numbers, nonces,
  the frame header segment, padding, the latch that refuses a sentinel frame
  after the first ML-KEM frame, and the receive-side drop of records in
  sentinel frames are not modelled.
- The DH ratchet field of the header is all zero in the code and is not
  modelled.

Extending the model with the planned X25519 step: the step lives in the two
rules `Sender_Pq_Step` and `Receiver_Pq_Step`, and the advertisement in
`Receiver_New_Key_Pair` and `Sender_Learn_Peer_Key`. An X25519 step would add
`diffie-hellman` to the builtins, an X25519 key to the advertisement, the DH
secret as a further input of `kdf('hybrid_message_key', ...)` and
`kdf('chain_key_pq', ...)`, and a `Break_X25519` rule as in the other two
files. The lemma `limit_pcs_rests_on_mlkem` should then become false (no
trace) for frames whose X25519 secret is honest, and a lemma per primitive
break can be added as in the pairing model.

Lemmas.

| Lemma | Meaning | Expected | Result |
| --- | --- | --- | --- |
| `executable` | A message sent in an ML-KEM frame is received, with no reveal. | verified | not run |
| `executable_after_rotation` | Two messages encapsulated to two different receiver keys are both received. | verified | not run |
| `pcs_body_key` | The body key of a frame encapsulated to a key the receiver created is secret unless that key's decapsulation key is revealed, whatever else is revealed (root, every chain key). This is healing for the sender's outgoing direction and, for a frame to a key created after a compromise, for the receiver's incoming direction. | verified | not run |
| `pcs_message` | The same for the message in the body. | verified | not run |
| `pcs_chain_key` | The chain key after such a frame is secret unless that decapsulation key or that chain key itself is revealed: the ML-KEM secret heals the chain. | verified | not run |
| `forward_secrecy_classical_chain` | Even with the frame's ML-KEM decapsulation key revealed, a frame's body key stays secret when the sender's chain state is revealed only after the frame was sent, unless the connection root was revealed or a sender chain key was revealed before the frame. Reveals of the receiver's chain state are excluded from this lemma, because a receiver that has not yet read the frame still holds a chain key from before it. | verified | not run |
| `limit_pcs_rests_on_mlkem` | With the receiver's decapsulation key revealed, the attacker can read a frame sent to that key (given a chain key, which it can get from a reveal). Healing in this ratchet rests on ML-KEM alone, as the spec states. | verified (an attack trace exists) | not run |

## Differences between code and documents found while modelling

1. **Root evolution transcript version byte.** The key schedule in
   ZWF-ROOT-EVOLUTION.md writes `transcript = H(..., [0x02], u64(e), ...)`.
   The code passes the record version (`RootEvolutionCrypto.transcriptHash`,
   called with `VERSION_SEPARATED`), and `evolve` refuses any version other
   than 3, so every transcript of 3.0.20 starts with `0x03`. The prose under
   the formula says the first input is the version byte; the formula itself
   shows the version 2 value.
2. **Whitepaper section 4, point 4.** It says that Android 3.0.12 to 3.0.18,
   which announce minor version 4, keep the earlier derivation. In the code
   of this branch `HandshakeManagerImpl.requireSeparatedKeys` refuses every
   peer below minor version 5, as PAIRING-HANDSHAKE.md says ("From 3.0.20 a
   peer below 5 is refused"). Point 2 of the same section still describes
   signatures "with an earlier peer", which no longer happens for the same
   reason.
3. **Whitepaper section 6.4.** It says "With Android 3.0.15 to 3.0.18
   evolutions stay on version 2". The code refuses a HELLO without flag
   `0x02` (`RootEvolution.refuseOutdatedPeer`) and runs only version 3, as
   ZWF-ROOT-EVOLUTION.md says under Version negotiation.
4. **"Keyed BLAKE2b KDF" for the handshake secret.** Whitepaper section 4
   says the master key goes through a keyed BLAKE2b KDF.
   `HybridKeyAgreement.combineSecretsPqAuth` computes an unkeyed BLAKE2b-256
   hash over the length-prefixed label and inputs; the keyed KDF
   (`CryptoComponent.deriveKey`) is used one step later for the three
   separated keys. In the symbolic model both are one-way functions, so the
   lemmas do not depend on this.
5. **Order of the inputs of `K`.** The two static-ephemeral X25519 terms
   and the two static keys enter `K` in the byte order of the static public
   keys, the other inputs in role order, and the roles come from the order
   of the commitments. PAIRING-HANDSHAKE.md and the whitepaper do not state
   this; a port has to take it from `HybridKeyAgreement`. Not a security
   issue, a gap in the spec.
6. **Alice's ephemeral ML-KEM key is unused.** Alice sends a full hybrid
   ephemeral key, and it is an input of `K`, but nothing is encapsulated to
   its ML-KEM half; only Bob's ephemeral ML-KEM key receives an
   encapsulation. The whitepaper's wording ("an ML-KEM-768 encapsulation to
   the peer's ephemeral ML-KEM key") is consistent with this, but does not
   say that only one direction has one. Post-quantum forward secrecy of the
   pairing therefore rests on Bob's ephemeral ML-KEM key alone.

No difference was found between the code and the documents on the
separated key labels, the ownership proofs, the Mode 3 capability MAC, the
contact record tag inputs, the root evolution key schedule (other than item
1), the store-before-prove order of the evolution, or the Mode 3-Full body
key and chain mixing.
