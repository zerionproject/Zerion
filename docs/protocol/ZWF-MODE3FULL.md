# ZWF: Zerion Wire Format and the Mode 3-Full Ratchet

ZWF is the wire format Zerion uses on an online connection between two paired
contacts. It carries a stream of fixed-size frames, each protected by an
authenticated cipher and by the Mode 3-Full ratchet. The ratchet gives forward
secrecy through its one-way symmetric chain, and post-quantum confidentiality
and post-compromise security within a connection through the ML-KEM layer.
From 3.0.20, between two peers that both announce it, every ML-KEM step also
carries an X25519 agreement between the current key pairs of both sides,
combined with the ML-KEM secret in one hash,
so post-compromise security within a connection rests on X25519 and
ML-KEM-768 together; with a peer that does not announce it (Android 3.0.19
and earlier, iOS) it rests on the ML-KEM layer alone (see "The ratchet" and
"The X25519 step" below and the security claims matrix). Across connections,
the contact's root key, which seeds every
connection, evolves with fresh hybrid
secrets between peers that both support it (see "Session resumption" and
ZWF-ROOT-EVOLUTION.md), so a copied root stops authenticating after an
evolution the copier did not take part in.

ZWF sits directly on a raw byte stream. That stream can come from Tor, from I2P,
or from any other carrier that provides an ordered reliable channel. The carrier
sees only fixed-size frames.

## Design goals

- Every frame is the same size, so the carrier cannot infer message length.
- A passive observer cannot link two frames to the same conversation without the
  per-contact tag key.
- A compromise of the current keys does not reveal earlier messages (forward
  secrecy) and the ratchet heals in later messages (post-compromise security)
  within a connection. A compromise of the contact root key heals at the
  next root evolution the attacker does not take part in, between peers that
  both support root evolution.
- The post-quantum layer contributes to every message, not only to the initial
  handshake.

## Constants

| Name | Value | Meaning |
| --- | --- | --- |
| `WIRE_VERSION` | 1 | Stream-header version field |
| `FRAME_LENGTH` | 4096 | Fixed on-wire size of every frame |
| `TAG_LENGTH` | 16 | Stream tag length |
| `STREAM_ID_LENGTH` | 8 | Stream identifier length |
| `NONCE_LENGTH` | 24 | XSalsa20 nonce length |
| `MAC_LENGTH` | 16 | Poly1305 tag length |
| `REPLAY_WINDOW_SIZE` | 256 | Receive-side reorder and replay window |
| `PCS_PROTOCOL_VERSION` | 6 | Version byte inside each Mode 3-Full header |
| `FLAG_X25519_RATCHET` | 0x20 | Mode 3-Full header flag: the sender runs the X25519 step and `dhPublicKey` is its X25519 key (from 3.0.20) |
| `MODE3_FULL_SEND_ROTATION_INTERVAL` | 16 | Own frames on a connection after which the next own frame rotates the ML-KEM key pair |
| `MODE3_FULL_RECV_ROTATION_INTERVAL` | 16 | Received frames on a connection after which the next own frame rotates the ML-KEM key pair |
| `MODE3_FULL_MAX_RECV_FRAMES_PER_KEY_PAIR` | 128 | Most peer frames in a row encapsulated to one of our key pairs; the next one closes the connection |
| `MODE3_FULL_RECV_SK_LRU_SIZE` | 32 | Recent decapsulation keypairs retained by the receiver |

ML-KEM-768 sizes: encapsulation key 1184, decapsulation key 2400, ciphertext
1088, shared secret 32. X25519 public key 32.

## Stream layout

A stream begins with a tag and an encrypted stream header, sent once on the first
frame. All following bytes are frames.

```
tag[16]                first 16 bytes of MAC(ZWF_STREAM_TAG, tagKey, streamId)
streamHeaderNonce[24]
MAC[16] + streamHeader ciphertext[10]     total stream header on wire = 50
frame[4096]
frame[4096]
...
```

Every sealed segment on the wire, here and in the frames, is the 16-byte
Poly1305 tag followed by the ciphertext (the NaCl `secretbox` layout).

Stream-header plaintext (10 bytes), encrypted under a dedicated stream-header key
with the random 24-byte header nonce:

| Offset | Field | Size |
| --- | --- | --- |
| 0 | version (uint16) | 2 |
| 2 | streamId (uint64) | 8 |

The chain key is not carried in the header. The receiver reseeds it from
`(rootKey, streamId, streamHeaderNonce)`, so an observer never sees keying
material.

## Frame layout

Each frame is exactly 4096 bytes and is made of three authenticated segments.

| Offset | Segment | Plaintext size | On-wire size |
| --- | --- | --- | --- |
| 0 | Frame header (segment 0) | 4 | 20 |
| 20 | Mode 3-Full header (segment 1) | 2346 | 2362 |
| 2382 | Body (segment 2) | payload + padding | payload + padding + 16 |

Frame-header plaintext (4 bytes):

| Offset | Field | Size | Notes |
| --- | --- | --- | --- |
| 0 | totalPayloadLength (uint16) | 2 | High bit of byte 0 is the final-frame flag; the length uses the low 15 bits |
| 2 | paddingLength (uint16) | 2 | Padding bytes are zero and are checked to be zero on decrypt |

Segments 0 and 1 are sealed with the classical message key. Segment 2, the body,
is sealed with the hybrid body key when a post-quantum shared secret is present
for that message. The maximum payload in one frame is
`4096 - 20 - 2362 - 16 = 1698` bytes. Larger records fragment across frames; in
production, reassembly is performed by the ZMM message layer, which scopes
fragments by message id, fragment index and count. The final-frame flag marks
the end of a stream, not the general reassembly mechanism.

## Frame nonce

The 24-byte nonce is derived structurally, never sent.

| Offset | Field | Size |
| --- | --- | --- |
| 0 | streamId (uint64) | 8 |
| 8 | frameNumber (uint64) | 8 |
| 16 | 0x80 domain marker | 1 |
| 17 | segment index (0, 1, or 2) | 1 |
| 18 | originator flag | 1 |
| 19 | zero | 5 |

Because `streamId` is bound into both the nonce and the chain-key seed, two
streams never share a nonce space even if a key derivation were to repeat.

## Mode 3-Full header

Segment 1 carries the ratchet state for the message. Its plaintext is 2346
bytes.

| Field | Size | Notes |
| --- | --- | --- |
| version | 1 | `PCS_PROTOCOL_VERSION` = 6 |
| flags | 1 | PCS enabled (0x01), DH ratchet (0x02), PQ enabled (0x04), Mode 3-Full frame (0x10); every receiver requires all four and ignores other bits. From 3.0.20 a sender also sets `FLAG_X25519_RATCHET` (0x20) on every frame |
| messageNumber | 4 | uint32; position of the frame in the stream, starting at 0; the receiver requires the next expected value |
| previousChainLength | 4 | uint32; always 0, ignored by the receiver (see below) |
| dhPublicKey | 32 | With flag 0x20: the sender's X25519 public key paired with the key in PK_ADVERTISE (see "The X25519 step"). Without it the field is ignored: Android 3.0.15 to 3.0.19 send zeros, iOS sends a fixed key |
| pqEpoch | 4 | uint32; always 0, skipped by the receiver |
| chunk PK_ADVERTISE | 1188 | type 0x10, index, length 1184, then the ML-KEM-768 encapsulation key |
| chunk KEM_CT | 1092 | type 0x11, index, length 1088, then the ML-KEM-768 ciphertext |
| chunk KP_ID | 20 | type 0x12, index, length 16, then the id of the recipient key used |

The three chunks let each side advertise its current ML-KEM encapsulation key,
send a ciphertext to the peer's advertised key, and name which key a ciphertext
was made against.

The header field `previousChainLength` (not the database column of the same
name) is a leftover of the earlier DH-ratchet header layout,
kept so the frame layout stays the one every peer parses. The sender always
writes 0 (`ZwfMode3FullStreamEncrypter`) and the receiver decodes it and does
nothing with it. It is not an epoch, a rotation count or a chain length, and
an ML-KEM rotation does not change it.

An ML-KEM rotation does not reset `messageNumber` or the frame number in the
nonce, and does not start a new symmetric chain: one chain runs for the whole
stream, with each frame's ML-KEM secret folded into it. The receiver requires
`messageNumber` to equal the next number it expects and builds every nonce
from its own count of frames read, so a frame dropped, repeated or reordered in
the middle of a stream makes the next frame fail authentication and the stream
is dropped. These checks cannot detect truncation at the end of a connection:
the sender never sets the final-frame flag on a contact connection, so a
stream cut after any whole frame looks the same as a connection that closed
there. Messages lost that way are sent again by the message layer, which
resends until the contact acknowledges them; the frame layer does not.

## The ratchet

Zerion runs a symmetric chain per stream with a post-quantum layer folded into
it. From 3.0.20, between two peers that both announce it, each frame that
carries an ML-KEM secret also carries an X25519 agreement between the
current key pairs of both sides, and the two secrets enter the chain and the
body key through one hash (see "The X25519 step"). With a peer that does not announce it the 32-byte `dhPublicKey` field
of the header is ignored and only the ML-KEM secret is mixed in, as up to
3.0.19 (Android 3.0.15 to 3.0.19 send the field as zeros, Android 3.0.14 and
earlier sent a fixed X25519 key there, iOS sends a fixed key; no Android 3.0.x
receiver before 3.0.20 parses it). Forward secrecy before the first ML-KEM
secret is mixed in is limited to the chain advance under a key a root-key
holder can reconstruct; from the first post-quantum contribution onward, every
key depends on an ML-KEM secret, and between two 3.0.20 sides on an X25519
secret as well.

Chain seeding. The per-stream initial chain key is
`KDF(PCS_STREAM_CHAIN, rootKey, streamId, salt)` where the salt is the random
24-byte stream-header nonce. Both sides feed the same inputs and reach the same
chain key. Per frame the chain advances with a chain-key KDF that produces the
next chain key and the message key.

Post-quantum contribution. For each message, if the peer's ML-KEM encapsulation
key is known, the sender encapsulates to it and obtains a shared secret. The
sender rotates its own encapsulation key at its next frame once it has sent 16
frames or received 16 frames on the connection since its last rotation. The
shared secret is folded in two places:

- Body key. `deriveHybridMessageKey(classicalMessageKey, sharedSecret)` mixes the
  post-quantum secret into the key that seals the body segment.
- Chain fork. `mixPqSecretIntoChainKey(nextChainKey, sharedSecret)` folds the
  post-quantum secret into the chain key itself, so the secret ratchets forward
  and every later message depends on it.

The frames a side sends before it has learned the peer's key carry an all-zero
ciphertext sentinel and no post-quantum secret; they are cover frames only.
The sender holds application records until the peer's key is known, and the
receiver enforces it as well: the pull protocol drops every record but cover
that arrives in a frame without a post-quantum secret. From the first frame
after that, the post-quantum layer is active and continuous. Because the shared secret is
folded into the chain, an attacker who records traffic and later obtains the
classical keys still cannot derive the body keys without also breaking ML-KEM.

Receive side. The receiver looks up its decapsulation keypair by the 16-byte key
id in the header, keeping up to 32 recent keypairs per connection so that
in-flight messages made against a rotated key still open. Keypairs older than
the one the peer last used are pruned and zeroized, but only once the frame
that used it has authenticated in full, so a frame that fails leaves every
keypair usable.

Rotation and the retention bound. A side rotates its keypair at its next frame
once it has sent 16 frames or received 16 frames since its last rotation (cover
frames count, and once the peer's key is known), as long as fewer than 32
retired keypairs are retained. The receive count matters because the two sides
pace their frames independently: while the peer sends at the active rate and
this side at the idle rate, the peer sends about five frames for each of this
side's, so a send count alone would leave about 85 peer frames on one keypair.
The receive count is shared by the connection's send and receive side and only
counts frames that authenticated in full. Retained
keypairs are pruned as soon as the peer uses a newer one, which every peer
frame does once it has read the newer advertisement. Rotation therefore pauses
only when the peer has not been heard from for about 512 of this side's frames;
the pause avoids evicting a keypair that the peer's frames still in flight may
be encapsulated to, which would break the connection. Rotation is thus bounded
by the peer's progress in that one case, not independent of the peer.

Old-key limit. A side counts the peer frames in a row that are encapsulated to
the same one of its keypairs. When a frame would be the 129th
(`MODE3_FULL_MAX_RECV_FRAMES_PER_KEY_PAIR`), it is refused before it is
decapsulated and the connection closes; the next connection starts with a new
keypair on each side (see "Session resumption"), and the message layer resends
what was not acknowledged. Opening frames with the all-zero sentinel are not
counted: they carry no post-quantum secret and the receiver drops every record
in them but cover. The limit covers the active keypair as well as retired ones,
because an adversary who blocks this side's outgoing frames also stalls its
writes, and a side that cannot send does not rotate. In normal traffic the peer
uses a new keypair from its first frame after it has read the advertisement,
so a keypair carries about 16 to 30 peer frames. 128 frames take about 96
seconds at the active rate and about 8.5 minutes at the idle rate. The margin
is for a peer whose receive path falls behind for a while, for example on a
slow database write or a stalled circuit: it keeps sending on the old keypair
until it reads the newer advertisement, and is cut off only after about a
minute and a half of that at the active rate, after which it reconnects. A peer
that goes silent is already cut off by the 20 second read timeout of Tor
connections; the limit bounds an adversary that holds back this side's frames
while letting the peer's through. Android applies the receive trigger and the
limit from 3.0.19; the iOS app applies neither.

Health signal. From 3.0.20 the limit is also reported. Android notes, per
contact and across restarts, when the peer last moved to a newer key pair of
this side and how many frames it accepted under an older key pair, or before
the peer used any, since then. A connection counts as stalled when it
reaches this limit under an older key pair, or when it ends with 64 or more
such frames, the last of them 30 seconds or more after the first and after
this side sent 16 frames without the peer moving, so frames only in flight
at a rotation do not count. Three stalled connections in a row, two with an
hour or more between them, or 512 such frames in all make the chat say that
the encryption was refreshed one way only, with the advice to check the
connection and, if it stays, to meet or exchange links again. Only a
connection on which the peer moved to a newer key pair and that did not end
stalled clears it; a connection that authenticates but on which the peer
never moves clears nothing. This is observed at the connection and changes
nothing in the frames or the ratchet; ZWF-ROOT-EVOLUTION.md, "Key progress",
has the details.

What each part gives. The one-way chain gives forward secrecy within a stream
against a copy of its current chain key. Against a later copy of the persisted
contact root key, forward secrecy comes from the ML-KEM layer: every
application frame mixes a secret encapsulated to a per-connection key pair that
is zeroized once the peer uses a newer one or the connection ends, so after the
first ML-KEM secret the chain cannot be rebuilt from the root. Only the opening
cover frames can be, and they carry no application data. A copy of the root
together with a key pair that is still held exposes the frames of the current
connection that depend on that key pair. The ML-KEM secrets also give
post-quantum confidentiality, the encapsulation to the peer's current key gives
post-compromise security for this side's outgoing frames (as long as the peer's
decapsulation key is not compromised), and rotating this side's own key pair
gives it for its incoming frames once the peer uses the new key.

When the incoming direction heals. The rotation counts cover every frame this
side sends and every frame it receives, cover frames included, and belong to
the connection: they start at zero with the connection's fresh keypair (see
"Session resumption") and are not carried over, because the keypair is not
either. After a copy of a side's
ML-KEM key, its incoming direction heals only once the peer encapsulates to a
keypair the copier never saw: on the same connection after this side has sent
or received 16 frames on it since its last rotation and the peer has received
the new public key and used it, otherwise on the next connection. An adversary
who holds back this side's outgoing frames delays this until they get through,
or until the peer has sent more than 128 frames in a row on one keypair of this side, when
this side closes the connection and the next one starts with a new keypair;
rotation pauses while 32 retired keypairs are retained. At the pacing of
ZTP-ZPP.md, 16 frames take about 12 seconds at the active rate and about 64
seconds at the idle rate.
These healing statements assume the attacker only observes after the copy. An
attacker that also holds the stream chain keys and injects frames can
substitute the advertised keys and keep its position until the connection ends;
one that also holds the contact root key can do so in later connections until a
root evolution it does not take part in.

## The X25519 step

From 3.0.20 the ratchet step of a frame combines the ML-KEM-768 secret with an
X25519 agreement between the current key pairs of both sides, between two
peers that both announce it. The ML-KEM secret is new on every frame; the
X25519 value stays the same from frame to frame until either side rotates its
key pair, so it adds healing at each rotation, not on every frame.

Key pairs. Every ML-KEM key pair a side makes (the one each connection starts
with and every rotation) gets a new X25519 key pair made at the same moment.
The two are kept, looked up by the ML-KEM key-pair id, retained, pruned and
zeroized together, so the rotation rules, the 32 retained key pairs and the
old-key limit above apply to both. Nothing of it is stored: like the rest of
the Mode 3-Full state it lives for one connection.

Announcement. A 3.0.20 side sets `FLAG_X25519_RATCHET` (0x20) on every frame,
opening frames included, and writes into `dhPublicKey` the X25519 public key
of the key pair whose ML-KEM key the same frame carries in PK_ADVERTISE. This
is the only capability signal. A receiver stores the peer's X25519 key
together with the ML-KEM key of the same frame, and only from a frame with the
flag; a frame without the flag leaves the peer without an X25519 key, whatever
its `dhPublicKey` field holds. Receivers up to 3.0.19 and the iOS app check
only the four required flags and do not read the field, so they are not
affected by it.

Checks on the key. A frame with the flag is refused, and the stream dropped,
when its X25519 key has the top bit set, is not below 2^255 - 19, or is one of
the encodings of a point of small order below (little-endian, as on the wire),
which include the all-zero key:

```
0000000000000000000000000000000000000000000000000000000000000000
0100000000000000000000000000000000000000000000000000000000000000
e0eb7a7c3b41b8ae1656e3faf19fc46ada098deb9c32b1fd866205165f49b800
5f9c95bca3508c24b1d0b1559c83ef5b04445cc4581c8e86d8224eddd09f1157
ecffffffffffffffffffffffffffffffffffffffffffffffffffffffffffff7f
```

The two further small-order encodings `ed...7f` and `ee...7f` are refused as
not below 2^255 - 19. The same check guards every peer key the Mode 3-Full
state holds (`Mode3FullX25519Keys`). An X25519 result of all zeros is refused
as well, on both sides (`CryptoComponentImpl.performRawKeyAgreement`).

When the step runs. A frame that carries an ML-KEM secret runs the X25519 step
when both sides announced it. The sender runs it when it holds an X25519 key
for the peer's ML-KEM key it encapsulates to and its own advertised key pair
has one. The receiver runs it when the frame has the flag and its own key pair
named by KP_ID has an X25519 key. The two rules agree, because each side sends
its X25519 key in the same frame as the ML-KEM key it belongs to: a 3.0.20
side runs the step on every frame with an ML-KEM secret to another 3.0.20
side, and never to an older peer, which never sends the flag. Opening frames
with the all-zero ciphertext sentinel carry no secret and run no step, but
they carry the flag and the key.

Construction. `H` is `CryptoComponent.hash` (unkeyed BLAKE2b-256) and `KDF`
is `CryptoComponent.deriveKey` (BLAKE2b-256 keyed with its key); both prefix
the label and every input with its length as a big-endian uint32.

```
x       = X25519(own private key, peer public key)
hs      = H("org.zerionproject/MODE3FULL_X25519_MLKEM_V1",
            x, ss, ct, X_sender, X_recipient)
mk_body = KDF("org.zerionproject/MODE3FULL_X25519_MLKEM_MK_V1", mk, hs)
ck'     = KDF("org.zerionproject/MODE3FULL_X25519_MLKEM_CK_V1", ck_next, hs)
```

- `ss` is the frame's ML-KEM-768 shared secret and `ct` the frame's 1088-byte
  ML-KEM-768 ciphertext (KEM_CT), so `hs` is bound to the exact ciphertext the
  secret came from.
- The sender uses the private key of the key pair it advertises in this frame
  (the new one when the frame rotates) and the peer's X25519 key that came
  with the ML-KEM key it encapsulates to. The receiver uses the private key of
  its key pair named by KP_ID and the frame's `dhPublicKey`. Both reach the
  same `x`.
- `X_sender` is the frame's `dhPublicKey`; `X_recipient` is the X25519 public
  key of the recipient's key pair named by KP_ID. The order follows the
  direction of the frame, so the same inputs give a different `hs` in each
  direction.
- `mk` and `ck_next` are the classical message key and next chain key that the
  chain KDF produced for this frame (see "The ratchet"). `mk_body` seals the
  body segment of this frame; `ck'` replaces `ck_next` as the chain key of the
  next frame.

A frame without the step uses the ML-KEM-only derivation above:
`KDF("org.zerionproject/MODE3FULL_MK", mk, ss)` and
`KDF("org.zerionproject/MODE3FULL_CK_PQ", ck_next, ss)`. The labels of the two
derivations differ, so a frame of one kind never yields the keys of the
other. The two output keys come from the same `hs` under different labels and
serve one purpose each; neither is an input of the step that produces it.
`x` is zeroed inside `H`, `ss` once `hs` is formed, `hs` once both keys are
derived, the replaced chain key at once and `mk_body` after the body segment.

Known-answer vector (`Mode3FullX25519RatchetTest`): with the X25519 key pairs
of RFC 7748 section 6.1 (Alice and Bob), `ss` the bytes 0x00 to 0x1f, `ct` the
1088 bytes `(0x60 + i) mod 256`, `mk` the bytes 0x20 to 0x3f and `ck_next` the
bytes 0x40 to 0x5f:

```
x            = 4a5d9d5ba4ce2de1728e3bf480350f25e07e21c947d19e3376f09b3c1e161742
hs (A to B)  = 2cc415c89b78241890958f93248a1629b1d2231586c6fa4fb9d15bf8fc30e280
hs (B to A)  = ba612b6ad30670bae6a154ad0bb7b364beecb4825e41df13f8e0afd3fae9a5e1
mk_body      = 537f6566945503ea05802ef87be27251bb75348ca12031cbf81dbb358332da48
ck'          = be53aa0fd3f244b77f98872a1f565c33fd528612b416e4c252e74252cb58b15b
```

`mk_body` and `ck'` are for the frame from Alice to Bob. A second vector
(`ZwfMode3FullX25519StreamVectorTest`) runs the same keys, `ss` and `ct`
through the stream encrypter and decrypter in both directions (root key the
bytes 0x80 to 0x9f, stream header nonce the bytes 0xb0 to 0xc7, stream 7 from
Alice and stream 9 from Bob, two frames each) and pins the SHA-256 of every
body segment, so a change in the order of the keys, the labels or the chain
is caught on the wire format itself. Both vectors were computed separately
from the RFC 7748 keys outside the code base.

Per connection, not per contact. A side refuses, and closes the connection on,
a frame without the flag after a frame with the flag has authenticated on the
same connection, and a frame with the flag whose ML-KEM secret it could not
combine with the X25519 step. A sender that has run the step on a connection,
or holds the peer's X25519 key, refuses to send an ML-KEM secret without the
step; it zeroes that secret, a key pair it has just made and the frame's
message and chain keys before it closes the connection. Nothing is recorded
across connections: each new connection decides afresh from the flag in its
own authenticated frames, so the step is opportunistic per connection between
two 3.0.20 phones. A persistent per-contact record would stop no attacker
that could make use of its absence: across connections only a holder of the
contact root key can produce frames without the flag, and such a party can
run the X25519 step itself as a man in the middle. A record would however
lock out for good a contact whose phone goes back to an earlier build (a
restored backup, an older package installed again) and would fix flag 0x20 in
place for every later release. Within a connection, only someone who holds
the stream chain keys can make a frame without the flag after one with it,
and such a party can forge any frame of that stream anyway (see "The
ratchet").

What it adds. After a copy of a side's state (its ML-KEM and X25519 private
keys and the chain keys), its outgoing frames heal through the encapsulation
to the peer's key at once, as before, and through X25519 once this side has
rotated, because the agreement then needs the new private key or the peer's.
Its incoming frames heal through both at the same point: once the peer uses a
key pair made after the copy, the peer's encapsulation and its agreement both
target a key pair the copier never saw. From then on a recorded frame stays
closed to the copier unless it breaks both X25519 and ML-KEM-768. The healing
statements of "The ratchet" (an attacker who only observes after the copy,
the old-key limit, the pause at 32 retained key pairs) apply unchanged, and
an attacker who holds the contact root key and is active can stay in position
until a root evolution it does not take part in. Confidentiality against an
attacker who records now and later breaks X25519 rests on ML-KEM-768 as
before.

## Stream identifiers and replay

Send stream identifiers are strictly monotonic and are persisted before first use,
so they are not reused across restarts or crashes (a database restored from
backup can hand back a used identifier). Because the chain seed is salted with
the random stream-header nonce, a reused identifier would not repeat chain keys
or (key, nonce) pairs, but it would repeat the stream tag, which links streams;
the counter is durable by construction.

The receive side validates each incoming identifier against a 256-wide window
that tolerates reordering and rejects replays; after a restart the persisted
high-water mark acts as a floor, so older identifiers are refused. The replay
check runs as soon as the encrypted stream header authenticates, before the
first frame is opened, so a replayed stream is refused before it can publish
any ratchet state (an attacker without the stream-header key cannot reach the
check with forged identifiers). Nothing outside the connection changes until
the first frame has authenticated: the connection is registered, the message
layer is offered the send queue and the onion rotation and client
authorization learn of the session only then. The exceptions are two
dial-side signals that come from the completed Tor connection alone (the
client authorization probe of a dial that reached the contact's authorized
address, and the dial backoff); ZTP-ZPP.md and ONION_CLIENT_AUTH.md section 5
describe them.

## Session resumption

A connection does not re-handshake. The connection handler re-derives the ZWF
session for that contact from the persisted **root keys** and **role**, and
starts a **fresh Mode 3-Full ratchet for each connection**: the Mode 3-Full
state is *not* carried over from a previous connection
(`ZtpConnectionEstablisher.resume()` calls `deriveSession(keys, sendEpoch,
alice)` and creates a new initial state), so a compromise of one connection's
ratchet does not extend to the next. Within a single connection, both
directions share one Mode 3-Full state under a lock, so a peer key learned
while receiving is available to the sender on the same connection.

The root key evolves. A connection between two peers that support it runs
the root evolution of ZWF-ROOT-EVOLUTION.md when one is due (between two
3.0.19 sides before any user record is sent, with earlier releases as an
attempt beside the records): the peers fold fresh X25519 and
ML-KEM-768 secrets into a new root, confirm it, and delete the old one, after
which a copy of the old root no longer authenticates in either direction. A
connection is keyed under one root epoch: the dialler chooses (its pending root
once the peer proved it holds it, its current root otherwise, and the current
root again for one dial after two dials under the pending root that never
authenticated) and the side that accepts answers under the same epoch. With a peer that does not support root
evolution, such as Android 3.0.14, the root stays the one agreed at pairing and
a compromise of it is not healed until the two re-pair.

Key lifetime. When a connection ends, the ML-KEM decapsulation keys of its
Mode 3-Full state, the stream chain keys, the session's direction root, tag
and stream-header keys and the copies of the root keys loaded for it are
zeroized, as are replaced chain keys on every frame and the Poly1305 subkey
after each segment. The cryptographic library's own key objects (the
ML-KEM private-key parameters it builds for each decapsulation) and values the
Java runtime copied are outside Zerion's control and are not zeroized.

## Component provenance

ZWF and Mode 3-Full are Zerion's own protocol work. The provenance of the
database and identity storage that hold the root key is recorded in
[README.md](README.md) in this directory and in the repository's NOTICE.md.
