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

## Status

Every lemma below was run with Tamarin, each in its own run with a limit of
30 minutes. The column "Result" gives what Tamarin reported:

- **verified**: Tamarin finished the proof. For an `all-traces` lemma this
  means no trace of the model violates it; for an `exists-trace` lemma it
  means Tamarin found a trace that satisfies it.
- **falsified**: Tamarin found a counterexample (none did; see the tables).
- **did not terminate within 30 minutes**: no result either way. This says
  nothing about whether the lemma holds.

Environment of the runs:

- Tamarin 1.12.0, built from the source of tag `1.12.0` with cabal (crypton
  held below 1.0); `tamarin-prover --version` reports
  `Git revision: UNKNOWN, branch: UNKNOWN`, compiled 2026-12-15.
- Maude 3.2 from the Ubuntu archive. Tamarin 1.12.0 lists it as unsupported
  (its list starts the 3.2 line at 3.2.1) and prints a warning, then runs.
- WSL Ubuntu 24.04.1, 20 cores, about 16 GB of memory. Each run used
  `+RTS -N4 -M4g -RTS` (four threads, at most 4 GB of heap); at most four
  runs at a time.
- Every result in the tables comes from a run on the files as they are in
  this folder. Where a lemma did not terminate on an earlier version of a
  file as well, the table says how many runs there were in all.
- Wellformedness: all three files pass every wellformedness check with
  `--derivcheck-timeout=0`. With the default limit of 5 seconds the message
  derivation check of `pairing_handshake.spthy` stops on its time limit and
  Tamarin reports that check as failed; it is a time limit, not a finding.

The column "Expected" gives what a hand analysis of the model predicted
before the runs.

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
tamarin-prover --derivcheck-timeout=0 formal/tamarin/pairing_handshake.spthy
timeout 1800 tamarin-prover +RTS -N4 -M4g -RTS --prove=kem_secret_secrecy formal/tamarin/mode3full_ratchet.spthy
timeout 1800 tamarin-prover +RTS -N4 -M4g -RTS --heuristic=o \
  --oraclename=formal/tamarin/root_evolution.oracle \
  --prove=post_compromise_security_bob formal/tamarin/root_evolution.spthy
tamarin-prover interactive formal/tamarin/
```

The first command only parses the file and runs the wellformedness checks;
run it first after every change. Give each lemma its own run with a time
limit (30 minutes is the limit used in the tables); `--prove` without a
lemma name proves all lemmas of a file in one run and does not stop on its
own for these files. The column "Run with" in the tables gives the options
of each run; "default" means none beyond the time and memory limits.

`root_evolution.oracle` is a goal ranking script for Tamarin's oracle
heuristic (`--heuristic=o`), in Python 3. It has to be executable; its first
line is the interpreter line that lets Tamarin start it. It puts first the
goals that close a case quickly in this model (the attacker's knowledge of a
fresh value, an X25519 value or a new root, and the case splits of the
`[reuse]` lemmas about a new root), and last the goals that walk back
through the state facts of earlier epochs. For
`post_compromise_security_alice` it also puts Alice's offer and Bob's
answer first. An oracle only changes the order in which Tamarin works on
goals; it cannot make a false lemma verified.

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
- **Reveal and break rules match on the shape of what they reveal** (the
  root evolution model carries key material instead, see there). A
  static key, an ephemeral secret or a decapsulation key is a fresh name
  (`~x`), a chain key or a session key is a KDF output with a fixed label.
  The rules match on that shape. Every value they can reveal has that shape
  in every reachable state, so this reveals the same values as a rule that
  matches any term, and it stops Tamarin from trying to unify every secret
  with every revealed state.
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

Proof aids in this file. `static_kem_secret` and `static_dh_secret` are
helper lemmas: the secret a party encapsulates to the peer's static ML-KEM
key, and the X25519 value of its ephemeral key with the peer's static key,
become known to the attacker only after the peer's static key was revealed
or the primitive broken. They are marked `[reuse]`, so that the lemmas
after them can use them, as are `injective_agreement_bob` and
`kci_resistance_bob`, which are verified. `kci_resistance_bob` hides
`injective_agreement_bob` (`hide_lemma`), so the two do not rest on each
other. `injective_agreement_alice` and `kci_resistance_alice` did not
terminate and are therefore not marked `[reuse]`: no result below rests on
a lemma that is not verified. The `Sent` and `RootKey` actions carry the
session (`tid`), so that `root_never_inside_a_sent_message` speaks about
the messages of the session that derived the root. Without that, the
lemma would also cover an attacker that learned another session's root by
a reveal and sent it to an honest party as its ephemeral key, which then
appears inside the ciphertexts that party sends; that is not what the
lemma is meant to state.

| Lemma | Meaning | Expected | Run with | Result |
| --- | --- | --- | --- | --- |
| `executable` | Alice and Bob can complete a run and agree on transcript and root with no reveal or break. | verified | default | verified, 21 steps, 137 s |
| `static_kem_secret` | Helper: the secret a party encapsulates to the peer's static ML-KEM key is known to the attacker only after the peer's static key was revealed or ML-KEM broken. | verified | default | verified, 14 steps, 8 s |
| `static_dh_secret` | Helper: the X25519 value of a party's ephemeral key with the peer's static key, the same with X25519. | verified | default | verified, 30 steps, 11 s |
| `injective_agreement_alice` | When Alice accepts, Bob ran with her on the same transcript (both static keys, ephemeral keys, ciphertexts, minor versions) and the same root, and no other acceptance of Alice shares it; unless a static key was revealed before, or both primitives were broken before. | verified | default | did not terminate within 30 minutes (three runs) |
| `injective_agreement_bob` | The same for Bob. | verified | default | verified, 494 steps, 59 s |
| `kci_resistance_alice` | With Alice's own static key revealed, an attacker still cannot make Alice accept Bob's identity without Bob's participation, unless Bob's static key was revealed or both primitives broken before. | verified | default | did not terminate within 30 minutes (three runs) |
| `kci_resistance_bob` | The same with Bob as the victim. | verified | default | verified, 513 steps, 73 s |
| `session_key_secrecy` | The root of an accepted run is secret unless the peer's static key was revealed before acceptance, that root itself was revealed, or both X25519 and ML-KEM are broken. | verified | default | did not terminate within 30 minutes (two runs) |
| `forward_secrecy` | Revealing both static keys after acceptance leaves the root secret, unless both primitives are broken. | verified | default | did not terminate within 30 minutes (two runs) |
| `secrecy_if_only_x25519_broken` | Root secrecy when every X25519 key is broken and ML-KEM is not. | verified | default | did not terminate within 30 minutes (two runs) |
| `secrecy_if_only_mlkem_broken` | Root secrecy when every ML-KEM key is broken and X25519 is not. | verified | default | did not terminate: the 4 GB heap limit was reached after 27 minutes |
| `agreement_alice_if_only_x25519_broken` | Non-injective agreement for Alice with X25519 broken and ML-KEM not. | verified | default | did not terminate within 30 minutes |
| `agreement_alice_if_only_mlkem_broken` | The same with ML-KEM broken and X25519 not. | verified | default | did not terminate within 30 minutes |
| `agreement_bob_if_only_x25519_broken` | Non-injective agreement for Bob with X25519 broken and ML-KEM not. | verified | default | verified, 9 steps, 9 s, using `injective_agreement_bob` |
| `agreement_bob_if_only_mlkem_broken` | The same with ML-KEM broken and X25519 not. | verified | default | verified, 9 steps, 9 s, using `injective_agreement_bob` |
| `root_secret_when_handshake_keys_leak` | Revealing the confirmation key and the exchange key of a run leaves its root secret: the root is independent of every key used during the run. | verified | default | did not terminate within 30 minutes |
| `root_never_inside_a_sent_message` | The root is never a message or a subterm of a message that the session that derived it sends during the handshake or the contact exchange. | verified | default | did not terminate: the 4 GB heap limit was reached after 13 minutes |

Why the expectations hold, in short: `K` contains `DH(eA,sB)` and the
encapsulation to Bob's static ML-KEM key, so a party without Bob's static
private keys cannot compute it even when it holds Alice's (key-compromise
impersonation); `DH(eA,eB)` and the encapsulation to Bob's ephemeral
ML-KEM key give forward secrecy; and each of the two primitives alone
reaches every property, because each property is carried by both a DH term
and a KEM term.

Why the lemmas on Alice's side did not terminate, as far as the partial
proof trees show: each side computes two X25519 values with the peer's
ephemeral key, which comes from the network, and Tamarin has to consider
every way the attacker can build that key from exponents it knows,
including products and inverses of exponents of other sessions. In the
partial trees of Alice's lemmas these candidate terms keep growing (for
example `'g'^(~sxB*x*~sx.1*inv(~exB))`), and the search runs into the time
or memory limit before it reaches the cases that close. Why Bob's lemmas
finish in about a minute and Alice's do not is not established; one
difference is that Alice accepts last, after Bob's contact record, so the
proof for her acceptance has to go back through more messages. Nothing in
the partial trees points to an attack, but a lemma that did not terminate
is not verified. The secrecy lemmas of this file did not terminate either.
A run stopped by the time limit leaves no partial tree, so whether the
cause is the same was not established.

## 2. Root evolution (`root_evolution.spthy`)

What is modelled. A pair starts at epoch `%1` with a fresh root; epochs
are natural numbers (Tamarin's `natural-numbers` builtin), the next epoch of
`%e` is `%e %+ %1`. Alice offers (INIT with a fresh X25519 key and a fresh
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
material    = <chain(e), e+1, ss, dh, transcript>
root(e+1)   = kdf('root_evolve', material)
confirm(e+1)= kdf('root_evolve_confirm_key_v3', material)
```

The four records travel inside the connection of epoch `e`, modelled as
authenticated encryption under the direction key `kdf('dir_a' or 'dir_b',
kdf('transport', <root(e), e>))`. Reveals: the first root and every
promoted root at any time (`Reveal_First_Root`, `Reveal_Evolved_Root`, which
also cover roots the code has deleted), and every pending root together with
its confirmation key at any time after it was stored (`Reveal_Pending_Root`,
also after it was dropped or replaced). The states carry the key material
and the rules compute the root and the confirmation key from it, so the
reveal rules do not need to match on the shape of a key. Frames under a
root are sent from persistent facts (`Alice_Send_Frame`, `Bob_Send_Frame`):
once a side has held a root, frames under it can appear at any later time,
which gives the attacker more than the code does.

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

Proof aids in this file: `kem_shared_secrecy` and `dh_shared_secrecy` are
helper lemmas (the ML-KEM secret and the X25519 value of an evolution that
answers Alice's own offer stay secret unless the primitive is broken),
marked `[reuse]`; `post_compromise_security_bob` is also marked `[reuse]`
and `post_compromise_security_alice` uses it. The lemmas that show a trace
fix the epoch to `%1`, the first evolution after pairing: a trace there is
a trace of the protocol, and it keeps Tamarin from searching backwards
through earlier epochs. The three `executable` lemmas come after the
helpers and name each step of the run they ask for (pairing, offer, answer,
Alice's derivation, both promotions) in the order the protocol takes them,
and exclude abandoned offers and dropped pending roots other than the one
abandon the recovery run needs. `executable_two_epochs` also excludes
replaced pending roots and asks for promotions on CONFIRM and DONE; the
actions `BobPromotesOnConfirm` and `AlicePromotesOnDone` only label which
message a promotion came from. In their first form, which named only the
promotions, none of the three finished within 30 minutes: Tamarin searched
through runs with abandoned offers and with messages the attacker builds
itself. "oracle"
in the column "Run with" means
`--heuristic=o --oraclename=formal/tamarin/root_evolution.oracle`.

Lemmas.

| Lemma | Meaning | Expected | Run with | Result |
| --- | --- | --- | --- | --- |
| `executable` | Both sides promote the same new root at epoch `%1` with no reveal or break. | verified | default | verified (trace found), 21 steps, 36 s |
| `executable_two_epochs` | Two evolutions in a row complete. | verified | default | verified (trace found), 40 steps, 1465 s (about 24 minutes) |
| `executable_recovery_after_lost_resp` | Bob stores a root whose RESP never reaches Alice; Alice offers again, Bob replaces the root and both promote the second one. | verified | default | verified (trace found), 29 steps, 10 s |
| `kem_shared_secrecy` | Helper: the ML-KEM secret Bob encapsulates to the key of Alice's offer is secret unless ML-KEM is broken. | verified | default | verified, 60 steps, 14 s |
| `dh_shared_secrecy` | Helper: the X25519 value Bob computes with the key of Alice's offer is secret unless X25519 is broken. | verified | default | verified, 124 steps, 19 s |
| `post_compromise_security_bob` | If the INIT Bob answered is the one Alice sent, the root Bob derives is secret, even when the root of epoch `e` is known to the attacker at any time, unless that new root itself is revealed or both X25519 and ML-KEM are broken. | verified | oracle | verified, 572 steps, 89 s |
| `post_compromise_security_alice` | If the RESP Alice accepts is the one Bob sent for her INIT, under the same old root, the root Alice derives is secret under the same conditions. | verified | oracle | verified, 180 steps, 11 s, using `post_compromise_security_bob` |
| `agreement_alice_pending` | When Alice stores a pending root, Bob stored the same root for the same epoch and old root before, unless the attacker knew the old root before. | verified | oracle | did not terminate within 30 minutes (two runs; in the first the 4 GB heap limit was reached after 21 minutes) |
| `agreement_bob_promotes` | When Bob promotes, Alice stored the same root before, unless the attacker knew the old root or the new root before. | verified | oracle | did not terminate within 30 minutes (two runs) |
| `agreement_alice_promotes` | When Alice promotes, Bob promoted the same root at the same epoch before, unless the attacker knew the old root or the new root before. | verified | oracle | did not terminate within 30 minutes (two runs) |
| `limit_active_holder_of_root_keeps_position` | An attacker that holds the root of epoch `%1` and is active makes Bob promote a root that Alice never stored and that the attacker knows without any reveal of that root. This is the documented limit (Limits, first point). | verified (a trace exists) | default | did not terminate within 30 minutes (two runs) |
| `stall_is_possible` | Bob can be left with a pending root that is neither promoted nor known to Alice. | verified (a trace exists) | default | verified (trace found), 9 steps, 11 s |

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
The agreement lemmas name the pair only on the side of the action they
start from; the matching action may carry any pair id. The old root is
part of both actions, and every root is fresh or derived from fresh
values, so the old root fixes the pair.

**About the limit lemma.** A first form of
`limit_active_holder_of_root_keeps_position` did not exclude reveals of the
new root. Tamarin verified it in 7 seconds with this trace: the attacker
reveals the first root, builds an INIT under it with its own X25519 and
ML-KEM keys, Bob answers and stores a pending root, the attacker reveals
that pending root (`Reveal_Pending_Root`) and sends a frame under it, and
Bob promotes it. That trace shows the reveal, not the limit. The form in
the file excludes every reveal of the new root, so the attacker has to
compute it from its own INIT; Tamarin did not finish that search within
30 minutes. Both are statements about traces that exist; neither is a
security claim, and the documented limit itself is not in doubt: an
attacker that holds the old root and builds the INIT knows every input of
the new root.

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
side's current chain key, and any receiver decapsulation key. A chain key
is always a KDF output with one of three labels (`stream_chain`,
`chain_key`, `chain_key_pq`). Each step stores the input of the chain key it
moves to in a persistent fact for its label and side, and there is one
reveal rule per label and side that outputs the KDF of a stored input. Two
restrictions (`Sender_Chain_Key_Wiped`, `Receiver_Chain_Key_Wiped`) allow a
chain key to be revealed only before the step that uses it, as the code
overwrites the chain key at each step. Together they reveal exactly the
current chain key of a side, at the time it is current. The restriction
`One_Connection` allows one connection per trace. Connections share no
secret in this model (each has its own fresh root, nonce and key pairs), so
a trace with several connections gives the attacker nothing a single one
does not; the restriction lets the lemmas name reveals without naming the
connection.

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

Proof aids in this file: `kem_secret_secrecy` (the ML-KEM secret of a
frame to a key the receiver created stays secret unless that key's
decapsulation key is revealed) is a helper lemma marked `[reuse]`.
`sender_chain_secrecy` (marked `[reuse, use_induction]`) and
`sender_message_key_secrecy` (marked `[reuse]`) are helpers for
`forward_secrecy_classical_chain`: the attacker can deduce a sender chain
key, or the message key derived from it, only if the root, a sender chain
key before that step, or a receiver chain key was revealed. Both are stated
over `KU`, Tamarin's fact for what the attacker can deduce, so that the
induction applies to the chain key of the step before. Both are hidden from
`limit_pcs_rests_on_mlkem`. The PCS lemmas come before them in the file and
do not use them. Two lemmas carry Tamarin's per-lemma heuristic attribute:
`sender_message_key_secrecy` uses `heuristic=C` and
`limit_pcs_rests_on_mlkem` uses `heuristic=s`; with the default ranking
neither finished within two minutes. The two lemmas that show a trace come
after the helpers and name the receiver's chain key at each receive (the
same chain key the sender used), and `executable_after_rotation` also
names the first frame of the stream and the receiver's two key pairs. These
are traces of the protocol; naming their parts keeps Tamarin from searching
through traces in which the attacker sends frames of its own.

Lemmas.

| Lemma | Meaning | Expected | Run with | Result |
| --- | --- | --- | --- | --- |
| `kem_secret_secrecy` | Helper, as above. | verified | default | verified, 5 steps, 1 s |
| `pcs_body_key` | The body key of a frame encapsulated to a key the receiver created is secret unless that key's decapsulation key is revealed, whatever else is revealed (root, every chain key). This is healing for the sender's outgoing direction and, for a frame to a key created after a compromise, for the receiver's incoming direction. | verified | default | verified, 8 steps, 1 s |
| `pcs_message` | The same for the message in the body. | verified | default | verified, 9 steps, 0 s |
| `pcs_chain_key` | The chain key after such a frame is secret unless that decapsulation key or that chain key itself (in any connection) is revealed: the ML-KEM secret heals the chain. | verified | default | verified, 10 steps, 0 s |
| `sender_chain_secrecy` | Helper, as above, by induction over the trace. | verified | default | verified, 112 steps, 2 s |
| `sender_message_key_secrecy` | Helper, as above. | verified | default (`heuristic=C` in the file) | verified, 81 steps, 1 s |
| `forward_secrecy_classical_chain` | Even with the frame's ML-KEM decapsulation key revealed, a frame's body key stays secret when the sender's chain state is revealed only after the frame was sent, unless the connection root was revealed or a sender chain key was revealed before the frame. Reveals of the receiver's chain state are excluded from this lemma, because a receiver that has not yet read the frame still holds a chain key from before it. | verified | default | verified, 14 steps, 1 s, using both helpers |
| `executable` | A message sent in an ML-KEM frame is received by a receiver on the same chain key, with no reveal. | verified | default | verified (trace found), 15 steps, 7 s |
| `executable_after_rotation` | The first two frames of a stream, encapsulated to two different receiver keys, are both received. | verified | default | verified (trace found), 31 steps, 22 s |
| `limit_pcs_rests_on_mlkem` | With the receiver's decapsulation key revealed, the attacker can read a frame sent to that key (given a chain key, which it can get from a reveal). Healing in this ratchet rests on ML-KEM alone, as the spec states. | verified (a trace exists) | default (`heuristic=s` in the file) | verified (trace found), 16 steps, 10 s |

The trace of `limit_pcs_rests_on_mlkem`: the receiver starts its stream and
its starting chain key is revealed; the receiver creates a key pair and
advertises it, the sender learns it and sends its first frame as an ML-KEM
frame to that key; the decapsulation key of that pair is revealed. The
attacker computes the message key from the revealed chain key,
decapsulates the ML-KEM secret, derives the body key and reads the message.
This is the documented limit (healing rests on ML-KEM alone), not a flaw.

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
