# Ethereum (ETH) Wallet and THORChain Swap Architecture

Architecture of the Ethereum wallet in the Zerion vault (ETH and the ERC-20
tokens DAI, USDT and USDC) and of swaps through THORChain from ETH, DAI,
USDT and USDC and from the user's own Bitcoin wallets to every asset the swap network offers, as of the 3.0.20 branch. Every statement is taken from the code; features that are absent
or switched off are named as such. Shared ZVault behavior (identity, password
layering, storage and crash safety, locking, network privacy, recovery,
release) lives in `WALLET_ARCHITECTURE.md`; the rules that gate changes are in
`WALLET_SECURITY_INVARIANTS.md`. This document covers only Ethereum and swap
specifics. The Ethereum wallet and the swaps have not had an external security
assessment.

Primary code: `zerion-android/src/main/java/com/professor/zerion/android/vault/wallet/eth/`
(wallet), `.../vault/wallet/swap/` (THORChain) and the screens `vault/ui/Eth*.java`.
The Ethereum code is pure Java: Keccak from BouncyCastle, secp256k1 and BIP32
from bitcoinj, and its own strict RLP and JSON handling. There is no web3
library, no WebView and no dapp browser.

## Keys and addresses

- **Seed.** A BIP39 mnemonic stored as a vault `WALLET` item for
  `WalletCoin.ETH`, created through the shared wallet store with the
  per-wallet password (`EthWalletSetup.create`). A new wallet gets 12 words
  from 16 bytes of `SecureRandom` entropy (`EthWalletSetup.newPhrase`). A
  wallet can also be restored from a phrase, or created from the phrase of an
  existing Bitcoin wallet in the vault (`reuseBitcoin`), which reads that
  phrase with the Bitcoin wallet's own password.
- **Derivation.** One account and one address per wallet, at the BIP44 path
  `m/44'/60'/0'/0/0` (`EthKeys.PATH`). The seed and the private key are wiped
  in `finally` after each use.
- **Address.** The last 20 bytes of the Keccak-256 hash of the 64-byte public
  key. Addresses are shown and stored in EIP-55 mixed-case form
  (`EthAddress`). Input is parsed strictly (`0x` plus 40 hex digits) and
  classified: a mixed-case address whose checksum fails is refused; an address
  in one case only has no checksum and needs an explicit confirmation
  (warning `NO_CHECKSUM`).
- **Address check.** The address is saved in settings at creation. Every
  signing derives it again from the phrase and refuses on a mismatch
  (`EthKeys.sign`). For a wallet with a password, the open from the list derives
  the address with the typed password and compares it with the saved one
  (`EthWalletManager.openChecked`, `EthWalletSetup.verifiedAddress`); a
  mismatch refuses the open. Receive of such a wallet asks for nothing more and
  returns the address checked at that open (`EthWalletManager.receiveAddress`),
  as long as that check belongs to this wallet, this wallet is the current one,
  the unlock of the Ethereum wallets is the same one and the saved address
  still equals it. The checked address is dropped when the wallet is closed,
  when another wallet is opened, when its password is changed, when it is
  deleted and when the Ethereum wallets or the vault lock, including the lock
  at the attempt limit. Receive then answers that the wallet has to be opened
  again. A wallet without a password derives and compares the address at each
  Receive. A swap into another of the user's Ethereum wallets asks for that
  wallet's password in the swap form and derives and compares its address the
  same way (`EthWalletManager.checkedAddress`), without opening it and without
  changing the current wallet or its checked address.
- **Showing the private key.** "Show private key" in the wallet settings
  shows the private key of `m/44'/60'/0'/0/0` as `0x` plus 64 lower-case hex
  digits and the address (`EthKeyExport`, `EthViewModel.revealPrivateKey`).
  The wallet password is typed again and tested through the counted path; a
  wallet without a password asks for the wallets PIN or password instead, and
  the secret that was asked must match what the wallet record says; showing
  the recovery phrase checks the same (`EthViewModel.revealPhrase`). A wallet
  without a password gets its first one only after the wallets PIN or password
  passed the counted check; `EthWalletManager.changePassword` reads from the
  stored record which secret it tests, and the dialog shows a field for the
  wallets PIN or password in place of the current wallet password. Before
  the key is returned, its text is parsed back, the address is derived from it
  and must equal the address saved at creation; otherwise the screen says that
  the private key is not available. The key is wiped when the screen closes,
  when the Ethereum wallets lock and when the vault locks. See cross-cutting
  invariant 11 in
  [WALLET_SECURITY_INVARIANTS.md](WALLET_SECURITY_INVARIANTS.md).
- **Start block.** A wallet restored with a date stores a scan start block
  estimated from that date at 12 seconds per block
  (`EthWalletSetup.blockForDate`). A wallet without a stored start block (a new
  wallet, or a restore without a date) starts its token history 12 blocks below
  the head at its first scan.

## Section credential, lock and wipe

- **Section credential.** The Ethereum wallets have their own PIN (at least 4
  digits) or password (at least 6 characters), separate from the vault password
  and from the Bitcoin and Monero section credentials. It is stored as a
  PBKDF2 hash (120,000 iterations, 32 bytes) under the settings key `eth._auth`
  (`WalletCredential.forSection(..., "eth")`). It is set up on its own the first
  time; it is not copied from another section. `EthWalletManager.changeCredential`
  exists but no screen calls it yet.
- **Throttle.** Every check of the section credential goes through
  `WalletCredentialThrottle`, with the failure count kept across restarts. The
  third wrong entry in a row locks the section again and starts a wait of 1 s
  that doubles with each further failure up to 300 s; the first two wrong
  entries invalidate the active send authorization.
- **Binding.** Unlocking the section captures the vault lock generation in a
  `LockBinding`; every session, review and authorization checks it again.
- **Lock.** A vault lock, or locking the section, calls `forgetAll`: polling
  stops, the section, the open wallets, the endpoint configuration, the cached
  health and the network sources are dropped, the send gate is invalidated, the
  balance cache forgets its in-memory copy and each wallet object forgets its
  state. A pending swap review is cleared by its own vault lock listener, and
  the screen's view model wipes the secrets it holds.
- **Per-wallet password.** The screens that create, restore or reuse a wallet
  require one (the wallet code also accepts a wallet without one). The phrase
  is sealed under it as for Bitcoin. The wallet list asks for it at every open
  of the wallet and the open is refused without it; the list shows a wallet
  screen only for an open that this list asked for. Every send and every
  deletion needs it again. The wallet stays open only while its screen is
  shown: the back arrow, system back, the removal of the screen (a screen
  rotation is not one) and a lock of the Ethereum wallets or of the vault close
  it, and the screen model then keeps no balances, history, shown assets or
  receive address of it. Changing it
  creates a new vault item with a new id and moves the journals, the settings
  and the fee baseline to it, with a `_move` marker that `heal()` completes or
  rolls back after a crash. Renaming changes only the display name.
- **Deletion** needs the section credential and the wallet password, and is
  refused while the journal holds unmined transactions unless the user
  acknowledges it. It removes the vault item, the journals, the settings and the
  balance cache entry (`EthWalletSetup.delete`).

## Network: endpoints, Tor isolation and the cross-check

All Ethereum and THORChain traffic goes over Tor and fails closed when no
SOCKS port is available. There is no direct mode. Plain HTTP is allowed only
to `.onion` hosts; clearnet hosts need HTTPS with TLS 1.2 or 1.3 and hostname
verification. Headers are capped at 16 KiB, JSON-RPC responses at 1 MiB
(4 MiB for log queries and full blocks), requests at 1 MiB. JSON is parsed
strictly (`StrictJson`): the response id must match, quantities must be
canonical hex, and the number of elements is capped (20,000, or 200,000 for
logs). THORChain sources and prices keep using `TorHttp` (HTTP/1.0, one
connection per request, status 200 only, 45 s read timeout, 120 s deadline).
Ethereum JSON-RPC uses its own client, described next.

**Transport** (`TorJsonClient`, reached through `EthRpc.tor` and
`EthRpc.torSend`):

- **Kept connections.** Reads use HTTP/1.1 and keep the connection open. A
  connection belongs to one pair of address and isolation tag and is never
  used for another, so the Tor isolation below is unchanged. At most 4
  connections are open per pair (`MAX_PER_KEY`, the number of questions asked
  at once), at most 16 wait unused, and an unused connection is closed after
  60 s. The socket path is the one of `TorHttp`: `TorSockets.open`,
  `TorSocks.connect` with the tag as SOCKS credentials, `TlsProtocols.restrict`
  and hostname verification. The client asks for no compression, reads bodies
  with a `Content-Length` or in chunks, refuses conflicting lengths, any other
  transfer or content encoding and repeated content types, and honours
  `Connection: close`. A connection is kept only after a complete answer with
  status 200.
- **Closed on lock and on save.** Every open connection is closed when the
  section or the vault locks and when the node settings are saved
  (`EthWalletManager.renewedHealth`, `TorJsonClient.closeAll`). A request that
  is under way at that moment ends without an answer, an answer that arrives
  later is not kept, and a wallet object that outlived the lock can only open
  one-off connections (`EthRpc.whileOpen`).
- **A dead kept connection.** When a kept connection fails before any byte of
  the answer arrived (the write fails or the stream ends at once), the read
  is asked once more on a new connection, and nothing is counted against the
  source. A timeout is not asked again, and a new connection that fails is
  not asked again. The watchdog of a request belongs to that request alone:
  once the answer is complete it can no longer close the connection, so a
  connection that goes back to wait is open. A connection that was closed
  while it waited is skipped when the next request picks one.
- **Places are always given back.** A place among the 4 connections of a
  pair is returned on every way out of a request, also when an unexpected
  error is thrown, so a failing request can never use up the places.
- **Ending a request** (`TorJsonClient.Stop`). A read can carry a stop
  token. When the token is stopped, the connection of that request is closed
  at once, also while it is still connecting or waiting for a free place.
  The request ends as a problem on the phone: it is not asked again and
  nothing is counted against the source. Connections of the same pair that
  wait unused stay open and usable. A broadcast never carries a token.
- **Broadcasts** always open a new connection, send `Connection: close`, are
  never kept and never repeated by the transport. `written` is true as soon
  as the request bytes were handed to the socket.
- **Time limits by kind of request** (`EthRpc.limits`, `EthRpc.sendLimits`):

  | Kind | Connect (SOCKS and TLS) | Silence | Whole answer |
  |---|---|---|---|
  | Small read, chain check | 12 s (onion 20 s) | 10 s | 10 s |
  | Large read (logs, full block) | 12 s (onion 20 s) | 25 s | 45 s |
  | Broadcast | 20 s (onion 25 s) | 30 s | 30 s |

  On top of these every request gets what is left of the budget of its call
  (30 s for a small read, 60 s for a large read, 60 s for a broadcast over
  all its nodes) as one overall deadline. The onion connect limit of a read
  (20 s) is shorter than the smallest budget (30 s), so after an onion that
  does not connect 10 s are left to plan again and ask another source.
- **A request cut by the budget.** A request that used up one of its own
  limits is a timeout of its source. A request that was cut by the budget
  of its call is a timeout of its source too when it had been running for
  at least 8 s (20 s for a large read; `EthRpc.BLAME_AFTER_MS`,
  `BLAME_AFTER_LARGE_MS`). Only a request that had less time than that when
  the budget ended is a spent budget, which is nobody's fault.
- **Why a request failed** reaches the caller (`EthRpc.Detail` on
  `EthRpc.RpcException`): could not connect, timed out, limited or refused
  (status 429 or 403), source trouble (status 500 and above), bad answer, a
  problem on the phone (Tor not ready, pool closed) or a spent budget. An
  answer under another status that carries a well formed JSON-RPC error with
  our id is an error reply of the node, as under status 200; a result under
  such a status is refused. The kinds that existing callers see
  (`TRANSPORT`, `MALFORMED`, `ERROR_REPLY`, `REFUSED`) are unchanged. An
  error reply with code 429, or with a message that speaks of a limit (rate
  limit, too many requests, request limit, quota, throttling, capacity), is
  marked as a limit (`RpcException.limitReply`).

**Built-in sources** (`EthEndpointConfig.DEFAULT_READS`, `DEFAULT_SENDS`), in
their order:

| Read source | Blocks per log query | Operator |
|---|---|---|
| `https://ethereum-rpc.publicnode.com` | 2000 | publicnode.com |
| `https://public-eth.nownodes.io` | 2000 | nownodes.io |
| `https://ethereum-rpc.polkachu.com` | 2000 | polkachu.com |
| `https://ethereum-json-rpc.stakely.io` | 1000 | stakely.io |
| `https://eth.blockrazor.xyz` | 25 | blockrazor.xyz |
| dRPC onion `http://7ikxpzt676bjj3vvgdfafryn3qtyvhf4oscja3wzv6ga2nzo2z3ugoqd.onion` | 100 | drpc.org |

| Send node | Operator |
|---|---|
| `https://rpc.flashbots.net/fast` | flashbots.net |
| `https://rpc.mevblocker.io` | mevblocker.io |
| `https://eth.rpc.blxrbdn.com` | blxrbdn.com |

The two lists share no address and no operator: a built-in read source is
never a send node and a built-in send node is never read from
(`EthSourcePoolTest.noBuiltInAddressAndNoOperatorIsInBothLists`).

- **User endpoints.** The user can enter a first read source, a second read
  source, a send node and an own node (`EthEndpoint`). A field left empty
  means automatic. An onion must be v3 over HTTP, a clearnet host must use
  HTTPS, an own node must be an onion; user info, query, fragment, IP
  literals, `localhost` and `.local` are refused, and URLs are at most 512
  characters. Providers that need an API key (Infura, Alchemy, QuickNode,
  Ankr, Chainstack, GetBlock, Blast, Etherscan, Moralis, NodeReal) are refused.
  Settings live under `eth._nodes` in the unchanged form (`readA`, `readB`,
  `send`, `own`, `ownCrossCheck`); a malformed entry blocks the network until
  the user confirms the settings again.
- **Operators.** Each endpoint has an operator: its registrable domain or its
  onion host, with pinned mappings (the dRPC onion, `drpc.org` and `drpc.live`
  are one operator; `publicnode.com` and `allnodes.com` are one;
  `mevblocker.io`; the Flashbots onion and `flashbots.net` are one;
  `blxrbdn.com` and `bloxroute.com` are one).
- **Read plan** (`EthSourcePool.plan`). The read candidates are the sources
  the user typed, in front, then the built-in list. Without an own node the
  wallet reads from a pair of candidates with different operators that are
  not both typed by the user. An own node is trusted alone, unless the user
  turns on its cross-check, which pairs it with a public candidate. A value
  is never decided by one public source.
- **Health of a source** (`EthEndpointConfig.Health`, with an injected clock).
  A failure (cannot connect, timeout, limited or refused, source trouble, bad
  answer) puts the source to rest. The rest grows with failures in a row:
  30 s, 1 min, 2 min, 5 min, then 10 min at most; a limited or refused answer
  rests at least 60 s. The row is forgotten only after 10 answered reads or
  broadcasts in a row without a failure (`Health.ANSWERS_TO_FORGET`); one
  answer or a passed chain check does not clear it, so a source that fails
  every second request rests longer each time. Failures of requests that
  started before the last counted failure of the same source are one
  failure. A problem on the phone, a request that was ended to give way and
  a budget that ended before the source had its time (see above) do not
  count. A JSON-RPC error reply counts only under the next rule. A resting
  source is not used for new work; after its rest it is a standby again and
  must pass the chain check before it joins a pair. Nothing brings all
  sources back at once. All of this is forgotten when the section locks or
  the settings are saved.
- **Error replies** (`EthCrossCheck.noteFailure`). When one source of the
  pair gives a result and the other gives a JSON-RPC error object that is
  not a revert for the same question, the error is held against the source
  that gave it: it rests like after any failure, for at least 60 s and with
  a new circuit when the error is a limit, and the read is planned again.
  When both give an error, it is an answer about the question and not about
  a source: nobody is blamed and nothing is asked elsewhere. A revert is
  never held against a source, and a disagreement is never asked again. One
  read is left out: a source that refuses a full block for the incoming
  scan stays in use while the other source reads the block.
- **Own node at rest.** An own node and a send node the user typed have no
  stand-in, so their rest is 30 s at most, whatever the number of failures
  in a row (`Health.withoutStandIn`). While an own node rests, reads end at
  once as unreachable instead of waiting for it again, and public sources
  are never used in its place.
- **Stable pair.** The pair in use is kept while both members are fine. When
  one fails only that one is replaced, by the first candidate that may pair
  with the other: one that was seen working first, then one not checked yet,
  then the resting one whose rest ends soonest. When no complete pair exists
  among sources that are not resting, the resting ones whose rest ends
  soonest are tried. A higher ranked source comes back only when the pair
  changes anyway, or when the pair was unchanged for 3 minutes
  (`EthSourcePool.RETURN_AFTER_MS`) and that source was seen working.
- **Failover inside one read** (`EthNetworkSource.failover`). When a source
  failed, the pair is planned again and the same read is asked again, at most
  two more times per call and inside the budget of the call (30 s, 60 s for
  logs and full blocks). The pair is also planned again when a source of the
  pair lost its chain check while the read was getting ready, for example
  through a failure that another question asked at the same time recorded.
  A disagreement, a revert, a wrong chain in the
  user's own settings and a malformed value are reported at once and never
  asked elsewhere. A built-in source that fails the chain check is set aside
  and the pair is planned again before any value is read. `readAll`
  asks again only the questions that came back unanswered. A spent budget
  ends the call as unreachable; a source is blamed for it only when it had
  at least 8 s (20 s for a large read) of that budget.
- **Standby checks.** Once a pair is in use the next two candidates are
  checked with `eth_chainId` in the background (`EthTogether.later`, one
  thread), each at most every 5 minutes, under a fresh random tag, without
  any address, so that the next failover lands on a source that was seen
  working. They stop when the section locks.
- **Log ranges.** A log query covers at most the smaller range of the pair
  (`ReadPlan.logsChunk`), read again for every chunk, so a scan follows a
  change of the pair. A pair with a source that allows no logs answers log
  questions as unavailable until the pair changes; no built-in read source
  is of that kind.
- **Send operator.** A send node is eligible only when its operator differs
  from the operator of every read source in use
  (`SEND_OPERATOR_NOT_DISTINCT` when none is eligible). A built-in send node
  is also left out when it shares its operator with one of the two swap
  sources, so the swap check of the send node holds for every node a
  broadcast may use. A send node the user typed is used alone: the built-in
  send nodes are not tried after it. A send is never handed to a read source
  of the pair in use. On top of that a built-in send node is left out when
  its operator answered a read of this wallet section since the section was
  opened (`Health.servedARead`, `EthSourcePool.eligibleSends`), which can
  happen when the user typed a read source of that operator and took it out
  again. This memory is kept when the settings are saved and forgotten when
  the section locks.
- **Chain check.** Each endpoint is checked with `eth_chainId` and must answer
  chain 1. A wrong chain marks it `WRONG_CHAIN` until the endpoint settings are
  saved again or the section locks. A built-in source or send node with that
  mark is set aside for the session: it is never part of a pair, never checked
  as a standby, never written to and never counted as answering on the node
  screen, and the other sources carry on. A read source the user typed or the
  own node with that mark stops every read with `WRONG_CHAIN` until the
  settings are saved, because a wrong network in the user's own settings must
  be seen and fixed. Reads require every source in the plan to be checked, so
  the pair in use is always two independent operators that both passed the
  chain check. A send node is checked before it is written to, unless it
  answered a chain check or a broadcast within the last 2 minutes; a send
  node is never asked any other read.
- **Tor isolation** (`EthTorIsolation`). Each stream uses a SOCKS user name
  built from an HMAC-SHA256 tag over the wallet id, a purpose (`eth-read`,
  `eth-send`, `eth-price`, `thor-a`, `thor-b`, `thor-status`), the endpoint
  id and a generation, keyed with a 32-byte secret drawn once per process.
  Two wallets, two purposes or two endpoints therefore never share a circuit,
  and the tags change with every app start. When a request to a source times
  out, cannot connect, is limited or refused, or brings an answer that cannot
  be used, the generation of that one wallet, purpose and source
  is replaced by a number that was never used before in the process, at most
  once per 10 s, so the next connection gets a new circuit and a dead source
  cannot make the phone build circuits without end. A change that was asked
  for inside those 10 s is not lost: it is made when the source is next used
  after the 10 s, so a source that comes back after a passed check never
  goes on over the circuit it was limited on. The unused kept connections
  of that source and tag are closed with every such failure. A request that
  was ended to give way changes no circuit. A new section session or
  saved settings start from a new number too, so a tag never comes back.
  Health checks use a fresh random tag each time.
- **Cross-check** (`EthCrossCheck`, `EthNetworkSource`). The two read sources
  are asked the same questions. Their heads must be within 3 blocks
  (`MAX_HEAD_SPREAD`), and balances, contract calls, code, receipts and logs
  are read at the lower head and must be equal on both. Nonces carry both the
  higher and the lower pending reading and must be plausible against the
  wallet's own unmined count (`EthNonce.plausible`); what a new send needs
  from them is described under Nonces below. The finalized block is the lower
  of the two. A
  disagreement or an unavailable source yields no value; the screen keeps the
  last known good value marked as not confirmed (`EthCrossCheck.Kept`). A
  read that is refused for a disagreement is never asked again on another pair
  inside the same read. When the same pair of built-in or added read sources
  (not a pair with an own node) has disagreed three times in a row, each at
  least 10 seconds after the one before and none more than 10 minutes after
  the one before, one member is rested like a source that failed
  (`EthEndpointConfig.Health.disagreed`): the lower-ranked one first, and when
  the pair that follows disagrees three times too, the member both pairs
  shared. A send review that is refused because the two nonce readings differ
  (below) counts as one such disagreement of the pair that gave the readings.
  Every accepted value still needs two sources that agree.
  The two sources are asked at the same time (`EthTogether`), each still over
  its own circuit, and every answer is parsed alone by the same strict reader:
  there is no JSON-RPC batch. A balance read groups its questions, at most 4
  at a time (`EthTogether.MAX_QUESTIONS`, `EthChainSource.readAll`), all
  pinned to the one head read for that cycle. Four is ETH and the three
  tokens, so the balances of one refresh are asked in one step.
- **Refresh cycle** (`EthWalletManager.pollOnce`). Opening the wallet screen
  starts a cycle at once, and so does coming back to it when the last
  successful read is older than 30 s; while the screen is open a cycle runs
  every 30 to 60 s. A cycle first reads the verified balances (chain id once,
  the head, then ETH and every shown token together) and publishes them, and
  only then tracks pending transactions, scans the history and fetches prices,
  reusing the head it already read. With nothing to track the tracker asks
  nothing. Counted per source with ETH, DAI, USDT and USDC shown: the first
  verified balance of a session takes 15 requests in 6 steps, a later one 5
  requests in 2 steps, a whole first cycle 22 requests and a whole later
  cycle 9, one of them the ETH balance at the new final block, which is not
  asked while the head has not moved. Each shown token costs 3 requests for
  its check in the first read and 1 request in every balance read; a hidden
  token costs none. (With two tokens the same counts were 11, 4, 17 and 8;
  before the questions were grouped a first read took 17 requests one after
  the other and a later cycle 15.) A wallet whose history has no token reference yet reads each
  token's balance once more in its first cycle, at the last scanned block
  or, while the scan is more than 64 blocks behind, at the block 12 below
  the head. Every start, stop and return gives
  the poll a new generation: a cycle of an older generation publishes nothing
  more and schedules nothing, so there is never more than one chain of
  cycles, and a poll started while a read for the same wallet is still under
  way uses that read. An unexpected failure inside a cycle ends that cycle
  only: the updating state is cleared and the next cycle is scheduled at
  the usual interval. The second publish of a cycle carries the balances and
  the hidden tokens the wallet has at that moment.
- **Broadcast** (`EthNetworkSource.broadcast`): `eth_sendRawTransaction` with
  the same signed bytes to the eligible send nodes in their order, resting
  ones last, at most three nodes and 60 s per broadcast. A node that was not
  written to is followed by the next. A node that was written to without
  echoing the expected hash makes the result uncertain and the next node still
  gets the same bytes. The result is accepted as soon as one node echoes the
  hash, otherwise uncertain when the bytes were written anywhere, otherwise
  not sent; an uncertain transaction stays tracked. The same bytes at several
  nodes are one transaction with one nonce and one hash, and nothing in this
  layer asks for a new signature.
- **Node screen** (`EthNodeSettings`). The block "In use now" names the read
  sources and the send node in use by host with their state and counts how
  many built-in read sources are answering. It is filled without a press and
  renewed every 5 s while the screen is open, from a thread of its own
  (`EthViewModel.watchNodes`, `EthWalletManager.checkedNodeStatus`); a source
  is checked for it at most every 5 minutes, and with an own node used alone
  the built-in read sources are not contacted for it.
- **Prices** (`EthPrice`) come from the Kraken public ticker over Tor with
  their own isolation tag. They are used for display, for the fee warning and
  for the amount field: when an amount is typed in currency, the price decides
  how many coins are sent, so a price is bounded before it is used. A
  stablecoin price (DAI, USDT, USDC) is accepted only between 0.8 and 1.25
  USD. Its EUR price is accepted only when the same reading carries the ETH
  price in USD and in EUR, the conversion they give (EUR per USD) lies between
  0.5 and 1.5, and the EUR price divided by that conversion lies between 0.8
  and 1.25; otherwise the coin has no EUR price. A stored EUR price outside
  0.4 to 1.875 is dropped when it is read back. An ETH price must lie between
  1 and 1,000,000. A new ETH price that differs by more than 30 percent from
  the last accepted one, while that one is younger than 24 hours, is held
  (`PriceGuard`): it is not shown and not used for typing an amount until a
  later reading, at least 10 minutes after the first held one and within 5
  percent of it, confirms it. A reading back within 30 percent of the last
  accepted price ends the hold. While a price is held, the value is not shown
  and the amount field takes coins only. The last accepted price and the held
  one are kept with their times in the wallet settings inside the vault
  (`ethPriceGuard`); a price stored by an earlier version counts as the last
  accepted one. The same rule holds for the Bitcoin price (per currency, in
  `BtcWalletSettings.accepted`, key `priceGuard`) and the Monero price (in
  `XmrWalletManager`, key `xmrPriceGuard`). The rule stops a single wrong
  reading; a source that repeats the same wrong price for ten minutes passes
  it, and a first reading with nothing to compare it to is accepted. The
  review always shows the coin amount that is sent. Prices are fetched every
  10 minutes plus jitter and count as fresh for one hour. One pair is asked
  per asset and currency (the asset's symbol followed by `USD` or `EUR`), for
  ETH and every token of the table, shown or hidden: 8 requests per fetch with
  DAI, USDT and USDC.
- **Fiat values.** Each asset row shows its balance's value in USD, or in EUR
  when EUR is chosen in the Bitcoin wallet settings, behind the same show or
  hide switch as Bitcoin (shown by default). Without a fresh price the value
  line of a confirmed balance stays empty; a confirmed balance is never
  valued with a stale price. An amount that is not confirmed, whether the
  whole wallet is shown as last known or one row is carried as not confirmed,
  is valued with the stored price only when that price is at most 24 hours
  old (`RATES_LAST_KNOWN_MS`); with an older price it shows no value.
- **One format for currency values** (`FiatText`). Every currency value in
  the Bitcoin, Monero and Ethereum wallets and on the vault home is written
  by one helper in one fixed form that does not follow the language of the
  device: Latin digits, a comma between groups of three, a dot before
  exactly two decimals, a space, then the currency code, for example
  `4,614.00 USD`. This is the convention of the coin amounts, which always
  use Latin digits and a dot, so one line never mixes two number forms
  (`1.538 ETH ≈ 4,614.00 USD`). No currency symbol is used. The value is cut
  after the second decimal and never rounded up. A value worked out from a
  price starts with the about sign (`≈ 1,538.17 USD`); the vault home row
  keeps its word "About". Where no price is known the line stays empty; no
  placeholder sign is written. The swap flow (form, preview, review,
  details, result, history) writes every currency value through the same
  helper and holds no currency format of its own.
- **Typed currency amounts** (`FiatText.typed`). A currency amount typed
  into a send or swap form may use a dot or a comma as its decimal mark
  when it holds exactly one mark, only Latin digits besides it and at most
  two digits after it: `10.5`, `10,5` and `1234,56` are read, each the same
  in every language. Anything that could be read two ways is refused and
  the amount counts as not entered: a mark followed by three digits
  (`1,234`, `1.234`), two marks (`1,234.56`, `1.234,56`), a space or any
  other grouping sign, digits of another script, a sign or an exponent.
  Because a grouping mark is always followed by three digits and a currency
  amount has at most two decimals, a single mark is never a grouping mark.
  The Bitcoin form uses the same rule, so a currency amount there has at
  most two decimals too. Coin amounts are not changed: they take a dot
  only. The amount fields use the plain decimal keyboard, which today lets
  through Latin digits and the dot only.
- **Age of the price on the send path.** In the Bitcoin and Monero send
  form, review and sent screen a price older than 20 minutes
  (`PriceAge.SEND_MAX_AGE_MS`) counts as no price: no currency mode, no
  value line and no conversion. The view model keeps the time of the price
  it published (the stored time for a price read back from the vault, the
  fetch time for a fetched one) and hands it out only for that exact price,
  so a price whose time is not known counts as old. When the price goes old
  while a currency amount is in the form, the form leaves currency mode and
  clears the field, on the next change and again when Review is pressed, and
  the form asks for a new price when it opens without a fresh one. The
  Bitcoin balance card keeps its own line and may still show the stored
  price. The Ethereum form gets only the price that is at most one hour old
  (`RATES_FRESH_MS`, published again with every refresh cycle), the same
  bound that the Ethereum fee warning uses.
- **Changing the asset on the Ethereum send form** (`EthSendAmount.asset`)
  always clears the amount field, so a number typed for one asset or as a
  currency amount is never read as coins of the next asset. Currency mode
  is kept only when the next asset has a fresh price.
- **Amount row** (`AmountRow`, `amt_row`). The Ethereum, Bitcoin and Monero
  send forms and the pay card of the swap form share one row under the
  amount field. Its first line is the value in the other unit, with the
  button that switches the typed unit at the end of that line; below it come
  the available amount, the 25, 50, 75 percent and Max buttons and a note
  line. The row finds the amount field that precedes it in the same parent
  and gives the value, available and note lines the start inset of the typed
  text, so the value sits directly under the typed amount on the same edge,
  also right to left. A screen hosts the row by including `amt_row` after the
  amount field inside the same vertical container; nothing else is needed.
  While no price is known the value line and the switch are invisible and
  keep their space, so nothing moves when the price arrives, and no `0.00`
  is shown. With a price and an empty field the line reads `≈ 0.00` and the
  code. A typed coin amount shows its currency value; a typed currency
  amount shows the coin amount, cut to at most 8 decimals (6 for USDT), and
  exactly that coin amount is sent. The text fields no longer reserve a
  helper line; the Bitcoin and Monero "send everything" text uses the note
  line of the row.
- **Review and sent screen.** When a price was known on the Ethereum send
  form, the review shows the coin amount with the same currency line under
  it (the typed currency amount, or the value of the typed coin amount), and
  the sent screen shows that line under its Amount row. The line is kept in
  the wallet screen only, from the form to the result of that one plan, and
  is dropped when the screen closes. The Bitcoin and Monero review and sent
  screens show the same line under the coin amount, written by the same
  helper, when the currency display is on and a price is known at review.
  It is worked out once per review, kept in memory with that review only,
  shown again on the sent screen of that send and forgotten with it.
- **Last known balances.** Every successful read stores the verified amount,
  its block and its time per asset in the wallet's history secret (`L` lines
  in `ETHH`). When the wallet is opened these are shown at once as last
  known, with their age, until the first verified read replaces them; a
  wallet that was never read shows that it was not read yet, not 0. They are
  display only: every send and swap check reads fresh verified values, and
  the send and swap forms show an available amount only when it is confirmed.
  The age shown is the oldest among the shown assets. A verified read that
  finds the same amounts renews the stored time once it is 10 minutes old.
  Nothing is written to the history secret after the section or the vault
  has closed.

## Who goes first: the turn, the background cycle and the screens

Before this design every network method of `EthWallet` was `synchronized` and ran
inside the journal lock of its wallet, and both view models ran all their
work on one thread. A review or a tap on Refresh therefore waited behind a
running background cycle, and reading stored balances waited behind the
network.

- **The turn** (`EthTurn`). One lock per wallet with three ranks: a user
  action (review, send, speed up, cancel, swap), a caller (a direct read asked
  by a screen) and the background cycle. A higher rank that waits goes before
  a lower one. The lock order is turn, then the journal lock, then the
  wallet's own small `state` monitor.
- **Giving way** (`EthGiveWay`, `EthStop`). The background cycle reads
  through a wrapper that refuses the next request while a user action waits
  for the turn. A request that is already under way is ended as well: when a
  user action starts to wait, the turn tells the step that holds it
  (`EthTurn.Holder`) and the step closes the connections of its running
  requests (`TorJsonClient.Stop`), so the user action does not wait for an
  answer that may never come. The step ends as "gave way"
  (`EthWallet.Pass.gaveWay`), nothing is counted against a source, no
  circuit is changed, and nothing half read is stored. The steps that give
  way to callers (tracking, scan, receipts) are ended the same way for a
  caller. Requests of user actions and of callers carry no stop token and
  are never ended. A broadcast is never ended either: it runs outside the
  token, and the rebroadcast of the tracking step does not go through the
  wrapper. After three steps given away in a row the cycle holds on to its
  turn, so it cannot be starved; such a step gets 3 s
  (`EthGiveWay.FIRM_GRACE_MS`) from the moment a user action starts to wait
  and is then ended like any other. A user action therefore waits at most
  3 s behind the background cycle, and usually not at all.
- **Readers never wait.** `balances()`, `history()` and the other stored
  views read under the `state` monitor only. A writer marks a short write
  section (`open()` and `shut()`); a reader that meets one is served the last
  stable view.
- **Asking ahead** (`EthAhead`, `EthChainSource.together`). The independent
  questions of a review (balance, nonce, code, fee history, simulation,
  token checks) are asked at the same time with at most 4 workers and then
  replayed to the unchanged sequential checks, so the checks and their order
  are the same as before and only the waiting is shared. An `Error` thrown
  by one question never leaves the other workers waiting: every worker gives
  its place back on every way out, and the `Error` reaches the caller after
  the other branches have ended (`EthTogether`).
- **One cycle at a time** (`EthWalletManager`). A cycle reads the balances,
  follows open payments, scans for transfers and resolves receipts. It ends
  as `VERIFIED`, `FAILED` or `POSTPONED` (`Listener.onCycleEnded`,
  `lastOutcome`, `lastVerifiedAt`). A postponed cycle runs again after 3
  seconds, the others after 30 to 60 seconds. `refreshNow` joins a running
  cycle: before the balances were read the running cycle is the answer,
  after that exactly one more cycle follows. Any number of requests in
  between adds nothing.
- **Lanes in the view models.** `EthViewModel` runs stored state on one
  thread (`EthUi`), network work on another (`EthNet`), address lookups on a
  third and node checks on a fourth; `EthSwapViewModel` has its own three.
  Stored state never queues behind the network. Each review, sender check
  and delete check carries a ticket; an answer whose ticket was replaced, or
  that arrives after the wallet closed or the section locked, is dropped and
  its secrets are wiped.
- **Inline states** (`EthInline`, `EthRefresh`). Refresh, review, speed up,
  cancel, Max, the sender check, the delete check, the swap quote and the
  swap status show a small progress mark with a short label in the screen
  and a calm error line with a retry in the same place. The status line of
  the wallet says "Last known" with the age while a refresh runs and says
  that the update failed when a cycle ends as `FAILED`; a postponed cycle is
  not shown as a failure.
- **What still covers the screen.** The "Working" box is kept for setting up
  and unlocking the section, making, restoring and deleting a wallet,
  changing a password and showing the recovery phrase. "Signing and sending"
  keeps its own screen that cannot be left, and a second send while one runs
  is refused and its secrets are wiped. Every confirmation question (contract
  destination, address without checksum, similar address, final review) is
  unchanged.
- **No second payment from a retry.** A read may be asked again from another
  source; a broadcast offers the same signed bytes to the next send node and
  never asks for a new signature (see the send section). Tests:
  `EthNoDoublePayTest`, `EthSameReviewTest`, `EthUserFirstTest`,
  `EthGiveWayNowTest`, `EthQuietReadsTest`, `EthAskTogetherTest`,
  `EthAheadErrorTest`, `EthFlowLanesTest`,
  `EthSwapFlowLanesTest`, `EthWalletFlowScreenTest`.

## Fees (EIP-1559 and the fee guard)

Transactions are EIP-1559 type 2, chain id 1 only, with an empty access list
and never a contract creation (`EthTx`, `EthRlp`). Signing is RFC 6979 ECDSA on
secp256k1 with low s; the signer recovers the sender from its own signature and
refuses on a mismatch. `EthFeeGuard` sets and bounds every fee:

- **Estimate.** `eth_feeHistory` over 10 blocks with the 50th and 75th
  percentile rewards from each source. The base fee is the higher of the last
  two `baseFeePerGas` values per source, then the higher across sources. The
  normal tip is the mean of the 50th percentile rewards; the fast tip is the
  median of the 75th percentile rewards over blocks with gas used, never below
  normal. Each tip takes the lower value across sources.
  `maxFeePerGas = 2 x base fee + tip`.
- **Disagreement.** The review warns (`FEE_SOURCES_DISAGREE`) when the base
  fees differ by more than 25 percent, the tips by more than a factor of 3, or
  the two fee histories are not identical.
- **Rise limit.** The base fee last used is stored per wallet (settings
  `eth._fee.<walletId>`). When the two histories are not identical and the node
  is not trusted alone, the base fee may rise above that baseline by at most a
  factor of 1.5 per hour, counted over at most 3 hours; with no baseline there
  is no estimate.
- **Caps.** Tip at most 50 gwei, max fee at most 500 gwei, gas limit times max
  fee at most 0.05 ETH. Gas is exactly 21,000 for plain ETH and for a cancel,
  and at most 100,000 for ETH to a contract, 120,000 for a token call and
  200,000 for a router deposit. The gas limit is the higher of both sources'
  estimates plus 20 percent, rounded up, and is refused above its cap. Every
  step of a plan is checked against these caps again (`EthSendPlan`).
- **Warning.** `HIGH_FEE_RATIO` when the fee cap exceeds 10 percent of the
  amount (in fiat when a fresh price is known).

## Send: plan, gate and fingerprint

- **Scanned address** (`EthWalletDetailFragment.scannedAddress`). The send
  form takes a plain `0x` address or an `ethereum:` link, with or without
  `pay-`, `@1` for Ethereum mainnet and a query. Only the address is used; an
  amount or gas value in the link is ignored. A link for another chain id, a
  function call such as a token `transfer` (whose address would be the token
  contract, not the recipient) and anything that is not 40 hex digits are
  refused. An address written all in upper case is turned into lower case and
  goes through the same checksum handling as a typed one.
- **Preparation** (`EthWallet.prepare`). The destination must parse, must not
  be the zero address, the own address, a pinned token contract or a THORChain
  router (`EthAddressGuard`). An address whose first 4 and last 4 hex digits
  match a different address from the wallet's journal or history needs the
  last 8 characters retyped (`EthPoisonGuard`, warning `LOOKALIKE_CONFIRMED`).
  A destination with code needs a confirmation (`CONTRACT_DESTINATION`). USDT
  and USDC go through `EthTokenGuard` (below). The transaction is simulated on both
  sources; a revert on either refuses it. The balance check subtracts the value
  and fee cap of every unmined transaction and pending token amounts.
- **Plan** (`EthSendPlan`). One plan holds at most 4 consecutive-nonce steps
  and a purpose: ETH transfer, token transfer, approve (only an approval of 0,
  a revoke), router deposit, speed-up or cancel. The plan checks the meaning of
  each step against its kind: an approve must name a THORChain deposit router
  as spender and an amount of 0 or exactly the amount it serves; a router
  deposit must call the allowed router with the planned vault, amount and value.
- **Review.** The review dialog shows the full destination in groups of four
  with the first and last six characters marked, the amount, the network fee
  per step and in total, and every warning, and notes when the clipboard changed
  since the address was pasted.
- **Gate** (`EthSendGate`). One authorization at a time, valid for 30 s. It
  needs the section credential, the wallet password, an unlocked vault with the
  same lock generation, and passing known-answer self tests (`EthSelfCheck`).
  It loads the phrase, re-derives the address and requires it to be the plan's
  sender, signs every step, verifies each signature, wipes the phrase and the
  password, and computes the fingerprint.
- **Fingerprint** (`EthSendFingerprint`). SHA-256 over a length-prefixed
  encoding with the domain `ZERION:ETH:SEND:v1`: wallet id, sender, chain id,
  purpose, the swap fingerprint when there is one, the replaced transaction,
  the approval amount, the fee cap and, for every step, kind, token, `to`,
  counterparty, amount, contract flag, chain id, nonce, gas, tip, max fee,
  value, data and the signed transaction hash.
- **Consume.** At send time the gate checks that the authorization is the live
  one, re-verifies each signed copy against its plan step, recomputes the
  fingerprint and compares it in constant time, checks the vault and the lock
  binding again, and marks itself consumed with a compare-and-set. A lock, a
  timeout or a second authorization invalidates it.

## Journal, nonces, speed-up and cancel

- **Journal first** (`EthJournal`, `EthJournalStore`). Under the wallet's
  journal lock every signed step is written to the journal as `SIGNED` with its
  raw bytes, and the journal is written durably (written, read back and
  compared) before anything is broadcast. Steps are then broadcast in order; a
  step that is not sent stops the later ones. Each result is written back as
  `SENT`, `POSSIBLY_SENT` or `NOT_SENT`. A step whose result could not be
  written stays `SIGNED` and is broadcast again by the next poll while its
  nonce is still free, after its signature is verified again.
- **Limits.** At most 512 records and 64 active ones; a new send is refused
  while a `SIGNED` record is queued. A missing journal is told apart from a
  corrupted one by a marker in settings, and a corrupted journal blocks sending.
- **Nonces** (`EthNonce`). While the journal holds no unmined record, a new
  send needs the two sources to agree exactly on the mined count and on the
  pending count (a pending reading below the mined one counts as the mined
  one). The next nonce is then that pending count, never below the local floor
  (one above every nonce the journal has not marked `NOT_SENT`). If either
  pair of readings differs, the review is refused as a disagreement of the
  sources and nothing is signed: one hostile or lagging source can cause a
  refusal, never a raised or a lowered nonce, and a payment made outside this
  journal that only one source shows as pending is not replaced. While an
  unmined record exists, the next nonce is the higher of the sources' pending
  nonce and the local floor, and the send carries `PREVIOUS_PENDING`. One
  exception opens a way out for a record that sits above a gap
  (`EthJournal.openGap`): when both sources agree exactly on the mined count
  and on the pending count, the pending count equals the mined count (nothing
  is pending below the waiting record anywhere), that count is below the
  nonce of an unmined record, and a nonce from that count upward and below
  the record carries no record other than `NOT_SENT`, the next send takes the
  lowest such nonce and carries `GOES_BEFORE_EARLIER`, which the review
  shows. With any difference between the sources no gap is opened and the
  rule above applies. The nonce of the waiting record itself is never given
  out again: a record that a send node accepted cannot be shown as not sent,
  so it stays tracked and can be mined once the gap is filled, or be sped up
  or cancelled as before. A plan below the local floor is accepted at send
  time only with that mark, one step, and an unmined record still above it.
- **Tracking** (`EthPendingTracker`, every 30 s plus jitter while the section is
  open). Receipts are read again for every watched nonce. A changed block or a
  missing receipt returns an included transaction to `SENT` (reorg). A
  transaction is `CONFIRMED` at 12 blocks and `FINAL` once at or below the
  finalized block. When no record for a nonce is mined but both sources show the
  nonce consumed, the record waits 12 blocks and is then `DROPPED`; a mined
  sibling makes the others `REPLACED`. Success needs evidence: a token transfer
  needs its `Transfer` log and an approve its `Approval` log, or the outcome is
  unclear. A router deposit receipt is not checked for the router's event; its
  outcome stays unclear and the swap status comes from the THORNodes (below).
- **Speed-up and cancel.** Offered for any unmined record with no mined
  sibling; a record unmined for 30 minutes is also shown as stuck. The original is decoded from its stored bytes and verified.
  The new fees are the higher of the original plus 12.5 percent and the current
  fast fee. A cancel sends 0 ETH to the own address with 21,000 gas. A router
  deposit can be cancelled at any time, but sped up only while its expiry is
  still inside the deposit window.

## Tokens and history

- **Pinned tokens** (`EthTokens`): DAI `0x6B175474E89094C44Da98b954EedeAC495271d0F`
  (18 decimals), USDT `0xdAC17F958D2ee523a2206206994597C13D831ec7` (6
  decimals) and USDC `0xA0b86991c6218b36c1d19D4a2e9Eb0cE3606eB48` (6
  decimals). All three are full wallet tokens: balance, receive, history,
  send, Manage tokens and the vault home row come from this one table, so a
  screen never lists tokens by hand, with one exception: the asset buttons of
  the send form. The swap assets take their tokens from the same table
  (`ThorAsset` is built from the `EthTokens` entries), so the pool name of a
  token cannot drift from its pinned contract.
  There is no way to add a token. Before use, each token
  is verified once per wallet object through the cross-check: the contract has
  code and `decimals()` and `symbol()` return the pinned values; a mismatch or
  a disagreement marks the token unavailable for the session, while sources
  out of reach leave it unverified and it is checked again on the next read.
  A check that both sources answer with an execution revert (error code 3
  with data) is a mismatch; any other error answer, or no answer, counts as
  out of reach.
  Amounts with more decimals than the token has are refused.
- **ERC-20 calls** (`Erc20Calls`). The function selectors are pinned and
  checked when the class loads. Approvals are exact: 0 or the exact amount,
  never unlimited.
- **Tokens an issuer controls** (`EthTokenGuard`). USDT and USDC can be
  paused by their issuer, and the issuer can block single addresses. Each such
  token has a fixed set of rules (`EthTokenGuard.rules`), and the class does
  not load when a token marked as issuer controlled (`issuerControls`) has no
  rules or a token with rules is not marked. Before a transfer, a router
  deposit, and a speed up of either, the contract is read through the
  cross-check, so both sources must give the same answer:
  - USDT: deprecated or upgraded means an app update is needed
    (`deprecated()`, `upgradedAddress()`), a nonzero fee rate or maximum fee
    is refused (`basisPointsRate()`, `maximumFee()`), a paused contract is
    refused (`paused()`), and a sender or counterparty on the issuer's block
    list is refused (`isBlackListed(address)`).
  - USDC: a paused contract is refused (`paused()`), and a sender or
    counterparty on the issuer's blacklist is refused
    (`isBlacklisted(address)`, a different function from the USDT one, with
    its own pinned selector). USDC is an upgradeable proxy: if a new
    implementation no longer answers these two questions, the calls fail and
    USDC cannot be sent until the app is updated.

  The counterparty is the recipient of a transfer and the router of a deposit.
  An answer that is not exactly 0 or 1, a read error, sources that disagree
  and sources out of reach all refuse the send. The user sees which token is
  paused or which token froze an address; anything else shows the general
  "token unavailable" text. DAI has no rules and is asked nothing. A cancel
  moves no tokens and is not checked.
  An existing nonzero USDT allowance is reset to 0 before a new one is set
  (`resetApprovalFirst`), because the USDT contract refuses to change a
  nonzero allowance. DAI and USDC accept the change, so they get one approval
  for the exact amount.
  A swap that pays USDC goes through `EthWallet.prepareRouterDeposit` with
  the USDC token like the other tokens: it refuses a hidden token, applies
  the rules above with the router as counterparty, reads the allowance
  through both sources and plans one exact approval followed by the deposit.
- **History** (`EthHistoryScanner`, `EthHistory`). Outgoing rows come from the
  journal. Token transfers in and out are read as `Transfer` logs of the
  verified tokens from the start block up to 12 blocks below the head, in
  chunks no larger than both sources allow and at most 20 chunks per scan; a
  range that fails 5 times becomes a gap row. When the log requests of a
  cycle fail, the ETH position still moves in that cycle and the count of
  failed tries of the range is kept; only when the sources are out of reach
  is the ETH read left out too. Removed logs are refused. Zero
  value token rows are hidden and incoming amounts below 0.1 unit are marked as
  small (`EthPoisonGuard`). Incoming ETH cannot be read from logs: it is
  inferred, without a sender, from a balance increase between two balance
  reads at final blocks while nothing is unmined. A wallet with no ETH
  baseline gets one in its first scan pass, from a cross-checked balance
  read 12 blocks below the head, however far the log scan still has to go.
  The ETH position is that baseline block and is kept apart from the log
  scan position: while the scan is more than 64 blocks behind it moves with
  the block 12 below the head, once the scan is that close it moves with the
  scanned block, and it never moves back, so ETH received while a long past
  is being scanned is listed and settled like any other. The position also
  waits while an own transaction is recorded as included and not yet
  confirmed at or below the block it would move to: after a reorganisation
  that record can name a block the transaction is no longer in, and settling
  then would store what the wallet spent as received. The next cycle that
  reads the receipt confirms the record or puts it back to unmined, and the
  position moves on. The history holds
  at most 1,000 rows;
  when a new row would pass that, the row with the lowest block is dropped.
  A shown token that is not verified is left out of the scan, so no log of
  an unverified contract is read, and it catches up later the way a hidden
  token does; ETH and the verified tokens are scanned and settled without
  it. A token whose check merely got no answer keeps its counted transfers
  (`F` line) and its looked up rows: while it catches up nothing new is
  computed for it, the catch-up adds the transfers of the blocks it missed
  to the count, and an increase without a transfer still becomes a plain
  incoming row afterwards. A token set aside by a mismatch or a
  disagreement loses the count, as a hidden one does. Sending or swapping a
  token that is not verified is still refused where the transaction is
  prepared.
- **Received at once** (`EthIncoming`, `EthHistoryScanner.recent`). An
  increase is listed in the same update as the balance that shows it, as
  received with details being looked up. Its amount is the last verified
  reading minus the reference (for ETH the stored baseline, for a token its
  `R` line in `ETHH`), minus the token transfers in and plus the token
  transfers out that the scan counted since the reference (`F` line, own
  transactions included), plus for ETH what the wallet itself spent there
  according to the journal (value and fee). A token amount is computed only
  when that reading is at or beyond the scanned block, so the counted
  transfers never reach past the reading: after a cycle whose balance read
  failed, or one that left the token out because its check gave no answer,
  nothing new is listed and the stored rows lose only what a stored
  transfer explains until the next verified reading. These rows are stored
  (`P`
  lines), so they come back after a restart. The baseline and the references
  are only ever set from a balance read at a final block, 12 or more below
  the head, never from a reading at the head. A shown, verified token with
  no reference gets one in its first successful cycle: at the scanned block
  or, while the scan is more than 64 blocks behind, at the block 12 below
  the head. From then on an increase is listed at once, also while a long
  past is still being scanned and after a restart, and stays listed until
  the scan reaches its transfer and replaces the row with it. The scan
  counts only transfers above the reference; one it finds at or below the
  reference is a history row and changes no looked up row, and a range
  that could not be read below the reference leaves the count as it is.
  The looked up rows of an asset keep their blocks joined: when a row is
  explained, cut or settled away, its blocks go to the row next to it. A
  transfer the scan stores takes its amount out of the
  row whose blocks hold it; what that row does not need goes to the rows
  next to it, up to 12 blocks away, and a stored transfer up to 12 blocks
  above the newest row counts against that row, each transfer once and
  whether or not a new amount can be computed. So a payment that a
  reorganisation moved by a few blocks is listed once, in the list and in
  the stored rows, and two separate payments of the same amount stay two
  rows. One case is left as it is: when a reorganisation puts an own
  transaction into a block that was already read and no newer verified
  reading arrives before that transaction has 12 confirmations, its amount
  is listed as received until the next verified reading; nothing is stored
  as settled from it. While an own transaction of that asset
  is unmined, has fewer than 12 confirmations or, for a token, is not yet
  passed by the scan, nothing new is computed: rows already shown stay with
  the same amount, and what arrives meanwhile is listed once the own
  transaction has settled. An own send, a fee or a swap deposit never
  becomes an incoming row; the token amount a deposit or transfer moved is
  taken from its `Transfer` log in the scan, not from the outcome noted in
  the journal. The scan stops 12 blocks below the head, so on every cycle the
  `Transfer` logs of the newest 12 blocks are read separately in one
  cross-checked request; a transfer found there is shown as receiving in
  place of the looked up row until the scan stores it. Once the ETH
  position has passed a looked up row, ETH becomes a stored balance
  increase. What a settled block lists beyond the looked up rows it
  replaced is taken off the looked up rows that start up to 12 blocks above
  it, so an amount that a reorganisation moved below the settled block is
  not listed twice while no new amount can be computed. Once the scan has
  passed a looked up token row, the transfers
  it stored are taken out of the looked up rows first, and an amount that
  the counted transfers up to that block do not explain then becomes a
  plain incoming row (`PLAIN_IN`), after one balance read at that block, so
  each row keeps the amount it was shown with.
  Where the transfers of a span are not all known (a gap above the
  reference, a token that was hidden or set aside by its check, data
  written before the `F` lines existed), the
  reference moves to the verified balance at the scanned block and no plain
  row is stored. A wallet created in the app starts from a zero reference,
  so what arrived before its first read is listed too.
- **Incoming plain ETH with its transaction** (`EthReceipts`,
  `EthCrossCheck.blockMoves`, `EthWallet.resolveReceipts`). A balance
  increase alone names no sender and no transaction. Where the app was
  refreshing while the ETH arrived, it looks the transaction up and shows
  the receipt as a row of its own with sender, transaction ID, block and
  date. This is for display only: the balance always comes from the
  cross-checked balance read, the balance change logic above still runs
  unchanged and is the fallback, and no row is ever counted into a balance.
  - **Window.** When two verified ETH readings that follow each other
    differ and lie 1 to 16 blocks apart (`MAX_WINDOW_BLOCKS`), the two
    blocks and the two amounts are kept as a window (`W` line in `ETHH`).
    Readings further apart are never looked into. At most 8 windows are
    kept (`MAX_WINDOWS`); windows never overlap.
  - **What is read.** After the balances, the pending tracker and the
    history scan of a cycle are done and published, each block of an open
    window is read whole with its transactions
    (`eth_getBlockByNumber(n, true)`, about 0.5 MB each) from one source:
    the first of the pair, and the second only when the first gives no
    usable answer. The request names the block and nothing else, so it
    does not carry the wallet's address. A failed block read is not held
    against the source for the other reads. The answer is limited to 4 MiB
    and 10,000 transactions, and every transaction in it must name the
    number and hash of that block, otherwise the block is not used. From
    the block the wallet takes the transactions whose `to` is its address
    with a value of at least 0.0001 ETH (`FLOOR`; smaller receipts are not
    looked up and never get a sender, so dust sent from a lookalike address
    cannot put that address into the list), and the hashes of the
    transactions its own address sent. A block with more than 8 such
    receipts is not used.
  - **Confirmation by both sources.** Each receipt is then asked by hash
    on every source of the pair (`eth_getTransactionByHash`): block number,
    block hash, sender, recipient and value must be the same on both and
    equal to what the block said. A transaction whose input in the block is
    larger than the parser takes (128 KiB) is not asked at all, and one
    whose by-hash answer or receipt cannot be parsed is left out: it gets no
    name, its amount stays in the balance change row, no source is marked
    out of reach for it and the other receipts of the block are still
    named. So a transaction that somebody else sends to the wallet cannot
    make the sources look unreachable to the rest of the wallet. A source
    that does not answer at all is still treated as out of reach. Then the existing cross-checked receipt
    call must give the same receipt on both, in that block, from that
    sender to the wallet's address. A receipt with status 0 is left out.
    Anything that does not agree means no row is named from that window in
    this cycle. With an own node that is trusted alone, that node answers
    alone, as for every other read.
  - **What the sources learn.** The block request tells one source which
    blocks the app looks at, not which address or transaction. The by-hash
    requests name one transaction to both sources. They use the wallet's
    read streams, on which the same sources already see the address in
    every balance read; no new host and no new stream is used.
  - **The rule.** The increase of a window is the later amount minus the
    earlier amount plus what the wallet itself spent in those blocks
    according to its journal (value and fee). While an own transaction is
    unmined or has fewer than 12 confirmations the window waits. If the
    confirmed receipts add up to exactly the increase, they replace the
    balance change row. If they add up to less, they are listed and one
    balance change row stays for the rest (ETH that arrived through a
    contract). If they add up to more, nothing is named and the balance
    change row stays as it is. The same holds when the window contains a
    transaction sent by the wallet's address that the journal does not
    know (the phrase is in use elsewhere): what it spent is not known, so
    nothing is named. A transaction from the wallet's address to itself is
    never taken as a receipt; made elsewhere, it also falls under that
    rule. An own cancellation (value 0 to the own address) is in the
    journal and is not a receipt.
  - **Cost.** Per refresh cycle at most 4 block reads
    (`BLOCKS_PER_CYCLE`) and 8 receipt reads that settle a named row
    (`CONFIRMS_PER_CYCLE`), no new step after 20 s, and the work stops at
    the first source that is out of reach and goes on in the next cycle. Blocks already read
    are kept in memory until their window is done, so a window of 16 blocks
    takes 4 cycles and reads each block once per session. A window whose
    blocks cannot be read, or whose sources disagree, is given up after 6
    failed attempts (`MAX_WINDOW_TRIES`) and stays a balance change row. A
    source that is out of reach while a named row waits to be stored does
    not count as an attempt, so a row that is already listed is not taken
    back for that reason. Sources that disagree at that step do count: it
    is one attempt, what was read for the window is forgotten, the named
    row goes back to the balance change row until the blocks were read
    again and agree, and the window rests for the remainder of that cycle
    while the other windows are still served. The same holds for a block
    read on which the sources disagree. After the 6 attempts the window is
    dropped and the amount stays a plain balance change row; a named row
    that both sources no longer confirm is never kept. Nothing is looked up in a cycle whose balance
    read was not verified, so a time without connection uses up no
    attempt. The work runs after the updating state of the cycle has ended
    and never delays the balance or the scan; the next cycle is scheduled
    once it has returned.
  - **Two steps.** A named receipt is listed at once, from memory, as
    receiving. It is stored (an `E` line of kind `NATIVE_IN` with amount,
    sender, transaction hash and block) once its block has 12 confirmations
    and the cross-checked receipt, read again, still says status 1 in the
    same block. If the transaction left that block, or the sources
    disagree about its receipt, what was read for the window is forgotten
    and read again. Because the window itself is
    stored, a receipt that was not yet stored is found again after a lock
    and sign in. A stored row is never removed or changed back; each hash
    is stored once.
  - **No amount twice.** The amount of a named receipt is taken out of the
    balance change row (looked up or stored) whose blocks hold it, each
    receipt once; a balance change row with nothing left is not listed. An
    open details screen of a balance change row whose row is gone in that
    form moves to the one balance change row that is left for its blocks
    (the rest after a part was named), or, when none is left, to the one
    named row in its blocks with the same amount. In every other case it
    closes; it never keeps showing an amount that is no longer a row. An
    open screen of a named receipt whose name was taken back closes too.
  - **Stored windows.** A stored window wider than 16 blocks is refused
    when the history is read, like any other malformed line, so the
    planner never walks a range that the app itself could not have
    written.
  - **Limits.** These stay balance change rows without a sender and
    without a transaction ID: ETH that arrives through a contract (an
    internal transfer, for example a swap payout from a router), receipts
    below 0.0001 ETH, ETH that arrived while the app was not refreshing
    this wallet (the two readings around it are then more than 16 blocks,
    about 3 minutes, apart; this includes everything received before the
    wallet was first opened), any window in which the sources disagree or
    cannot be read 6 times, and any window with a transaction of the same
    phrase made elsewhere. Outgoing transactions made elsewhere with the
    same phrase are not listed.
- **Hidden tokens** (`EthSettings.hiddenTokens`, `EthWallet.setHiddenTokens`).
  Each Ethereum wallet has its own list of hidden tokens, set under Manage
  tokens in the wallet's settings sheet with one switch per token (DAI, USDT
  and USDC). ETH has no switch and cannot be hidden: `EthTokens.hideable`
  refuses it, and storing it is refused. A new wallet and a wallet made before
  this list existed hide nothing. The stored list names only hidden tokens,
  so a token the list has never seen is shown: USDC appears in every wallet,
  also in one made before USDC was a wallet token, until the user hides it,
  and a list stored before then reads unchanged. A hidden token is left out of the wallet's
  asset list, its balance and fiat value, the vault home row and its total, the
  send form, and the swap form both as the asset paid from this wallet and as
  the asset received into it; when another wallet receives a swap, only that
  wallet's shown tokens are offered. `prepare`, `prepareRouterDeposit` and the
  swap quote refuse a hidden token too, before any network request. The hidden
  list is checked again at commit time: `EthWallet.send` refuses a token
  transfer, approval or router deposit of a hidden token before it is signed
  (a speed up or cancel of an unmined payment is still allowed), and
  `ThorSwapService.confirm`, `recheckBitcoin` and `recordBitcoinDeposit` refuse
  a review whose paid or received token was hidden after the review was built,
  with `TOKEN_UNAVAILABLE`, before anything is signed or broadcast. The balance
  refresh and the history scan read the hidden list once per run, so a token
  switched during a run is in exactly one of the two lists. Its contract is no
  longer read for
  that wallet: no code and `decimals`/`symbol` check, no `balanceOf`, and no
  `Transfer` log request in the history scan or the newest 12 blocks.
  Journal and history rows of the token stay, and so do swap records to or
  from it: unmined payments and open swaps are still followed, sped up or
  cancelled as before. When a token is hidden, its last known amount above
  zero is kept in the wallet's vault settings (`hb`), so it survives a lock or
  a restart, and is used only to warn before the wallet is deleted. When a
  delete starts and the wallet has a hidden token, that token's balance is
  read fresh at that moment (code and `decimals`/`symbol` check, then
  `balanceOf`, cross-checked by both sources); the fresh amount is used for the
  warning and replaces the stored one. If that read fails, the sources
  disagree or the wallet is not open, the delete dialog warns that a hidden
  token may still hold funds.
- **Switch errors.** If saving a switch fails (a password change not yet
  finished, a storage error, or the section locked), the switch goes back to
  its stored position and the usual error text is shown.
- **Asking before hiding.** The switch asks first when the token's last known
  balance is above zero, when an unmined journal record moves it (or the
  journal cannot be read), or when an open swap record in any wallet pays from
  or into it in this wallet, or pays it to an entered address that is this
  wallet's own address (or a swap journal cannot be read, or this wallet's
  stored address cannot be read while a swap to an entered address is open).
  Turning a token
  on again reads its balance and history at once.
- **Catch-up after showing a token again.** When the scan first runs with a
  token hidden, the history stores the next block it has not read for that
  token (`B` lines in `ETHH`). While the token is hidden the shared scan moves
  on without it. Once it is shown again, its `Transfer` logs are read from that
  block up to the shared scan position before the shared scan continues, so
  transfers that arrived while it was hidden are found however long it was
  hidden. The limits are the existing ones: the range starts no earlier than
  the wallet's start block, each request covers at most as many blocks as both
  sources allow (never more than 10,000), the catch-up reads at most 10 such
  chunks per refresh and the shared scan uses the rest of the 20, so the shared
  scan and the incoming ETH check near the head keep running during a long
  catch-up. A chunk that fails 5 times becomes a gap row, and the history
  keeps at most 1,000 rows. A stored catch-up block below the wallet's start
  block is raised to the start block. A `B` line for a pinned token that is
  switched off in the token table is ignored, so the history stays readable;
  no token is switched off today.
- **A token that became a wallet token later** (`Token.addedLater`,
  `EthHistory.unreadFrom`; today USDC). A history written before the token
  was read has no rows of it. When a scan starts and the history has scanned
  blocks but knows nothing of the token (no catch-up block, no reference
  balance, no flow and no row), the token gets a catch-up block at the
  wallet's start block, in the existing `B` line. Its `Transfer` logs are
  then read by the catch-up above, with the same limits, so earlier USDC
  transfers of an existing wallet appear without a new stored format. This
  also holds when the token is hidden at that moment: the block is kept and
  worked off once it is shown. The mark is set once: after the catch-up the
  token has a reference balance. If that reference could not be read in the
  same cycle and the token still has no row, the range is read once more in
  the next cycle; this costs requests but cannot add a row twice, because
  the mark needs a history without rows of the token. A new wallet reads
  USDC in the shared scan from its first cycle and is not marked.

## Transaction dates, details and the Pending group

- **Block time read** (`EthWallet.blockTime`, `EthCrossCheck.blockTime`). The
  date of a row that is in a block is the timestamp of that block. It is read
  when the user opens the details of a row whose block time the wallet does
  not hold, one block per request; showing the list asks for nothing. The
  request is `eth_getBlockByNumber` with the block number and `false` (no
  transaction bodies), sent through the cross-check: the sources must answer
  with the number that was asked, the same block hash and the same timestamp,
  and a missing block or a timestamp of zero is a malformed answer. A time
  more than 2 hours ahead of the phone's clock is refused. A wallet that is
  closed, or whose section is no longer open, makes no request and hands out
  no stored time. While the read runs the Date row says that the date is
  being read; when it fails the row falls back as described under Date row,
  and the block is asked again the next time details are opened. The time
  is used for the Date row only.
- **What is kept** (`EthJournalStore`, wallet secret `ETHT`). A time is stored
  only when its block has 12 confirmations against the head the wallet last
  showed (`EthPendingTracker.CONFIRMATIONS`). Before that it is shown for the
  session and read again later. `ETHT` is ASCII text: the line `ZETHT1`, then
  one `block,seconds` line per block, lowest block first. It holds at most
  1,000 blocks; when one more would pass that, the lowest block is dropped.
  A line that cannot be read is skipped and a text with another first line
  reads as empty. Nothing is written for a wallet id that has no Ethereum
  wallet record. `ETHT` is removed with the wallet and moves with it when its
  own password changes, together with `ETHJ`, `ETHH` and `SWAPJ`. History
  rows carry the kept time of their block, so a date that was kept is shown
  in later sessions without a request.
- **Details screen** (`WalletTxDetailScreen`, `WalletTxView`, `EthTxViews`).
  Bitcoin, Monero and Ethereum use the same details screen. Under the amount
  and a status pill of one or two words it has four fixed rows, in the same
  order for every coin: Date, Amount, Network fee and Transaction ID. Below
  them come the Status sentence, Confirmations, Block, the From or To
  address, Total and notes, each only where the row has it. An open screen
  follows its row as the history updates and is bound again only when what
  it shows changed. It closes on its own once the wallet is no longer open,
  and so does an open sent screen.
- **Transaction ID row** (`WalletTxRows.txid`, `WalletTxId`,
  `WalletTxIdText`, `wtx_row_copy`). One row per ID with the label
  "Transaction ID" (or "Transaction ID 1 of 2"), in the monospace face, left
  to right in every layout direction. The row shows the first 8 and the last
  6 characters with an ellipsis between them on one line. The copy button
  always copies the full ID, through the app's clipboard helper
  (`SecureClipboard`), and is the only way to copy it: the text is never
  selectable, shortened or opened, so the system selection cannot copy it
  around that helper. A tap on the row opens the full ID over several
  lines, and another tap on the row or on the ID closes it; an opened ID
  stays open while the screen follows its row. A view accepts an ID only in
  the full form of its coin: `0x` and 64 lower case hex characters for
  Ethereum, 64 lower case hex characters for Bitcoin and Monero; anything
  else is left out and the row says the ID is not known. An Ethereum row
  carries the hash of its own transaction: the journal hash for an own
  payment, the hash of the log for a token transfer, the hash of the
  confirmed transaction for a named plain ETH receipt. An incoming amount
  that was found from a balance change has no transaction to name and says
  "Not known, found from a balance change"; an own payment that has no hash
  yet says "Not known yet". The swap result inflates `wtx_row_copy` itself
  with the full ID: there the text view shows it on one line with the
  ellipsis in the middle and opens and closes on a tap by itself. Addresses
  use `wtx_row_address`, which keeps the full text over several lines and
  is not selectable either; its copy button is the way to copy it.
- **Row kinds** (`EthWallet.HistoryRow.kind`, `EthText.kindLabel`). An own
  row carries the kind of its journal record. A token approval is listed as
  "Token approval" with the approved amount and no minus sign, its Total is
  the fee alone, and a note says it moves no coins. A deposit into a swap is
  listed as "Swap deposit" with the amount and asset paid in. A cancellation
  is listed as "Cancellation" with a note. The list line reads kind, a
  middle dot, then the state. The tracker never proves the outcome of a
  router deposit from a log, so its journal outcome stays `UNCLEAR`; because
  a receipt with status 0 is always stored as failed, the screens treat a
  router deposit that is in a block with that outcome as succeeded
  (`EthText.outcome`): the pill says confirming or confirmed and the Total
  is shown. The journal record and the tracker are unchanged, and a token
  transfer without its `Transfer` log still says not clear.
- **Order of the list** (`EthWallet.history`). History is ordered by block,
  newest first, across all assets; within one block by log index, highest
  first. An own payment that has no block (`NOT_SENT`, `DROPPED`,
  `REPLACED`) is placed at the block that was current when it was made. That
  block is estimated from the time of the record and the nearest known pair
  of block and time (a kept block time, a stored last reading, or an own
  payment that is in a block), at 12 seconds per block. Without any such
  pair it is listed first. Nothing is stored for this.
- **Date row.** A row in one block shows the time of that block; a looked up
  row that spans several blocks shows "No later than" the time of its last
  block. Until the block time is known, an own payment shows the time its
  journal record was made and every other row says the date is not known
  yet.
- **Network fee and Total.** A received row says the fee was paid by the
  sender. An outgoing transfer that is not in the journal says the fee is
  not known. An own payment that never left (`NOT_SENT`, `DROPPED`,
  `REPLACED`) says no fee was paid and has no Total. An own payment whose
  record holds the fee it paid shows that fee; its Total is amount plus fee
  only when the outcome is `SUCCEEDED` (for a token both amounts are named),
  the fee alone when it failed on the network, and left out while the
  outcome is pending or not clear. Before the paid fee is known the row
  shows the fee limit of the transaction as "Up to".
- **Failed payments.** An own payment counts as failed from the moment the
  journal holds it as `FAILED_ONCHAIN`, or as included with the outcome
  `FAILED`. The pill and the Status row then say failed in the danger tone,
  the headline shows the amount without a minus sign, and the text a screen
  reader gets names the amount and the state in place of "Sent". The same
  headline and spoken text are used for a payment that never left.
- **Transfers of one transaction.** Each `Transfer` log is its own row. The
  row and its key carry the log index, so two transfers of the same token in
  one transaction are two rows and each opens its own details.
- **Speed up and Cancel.** Both actions of the details screen are handed to
  the wallet with the hash of the shown payment. When that payment can no
  longer be replaced, the wallet's error text is shown.
- **Pending group** (`WalletTxList`). The wallet screen lists Pending above
  History, and the History heading is shown only while something is pending.
  On Ethereum Pending holds an own payment whose journal state is unmined
  (`SIGNED`, `SENT`, `POSSIBLY_SENT`), an incoming amount that is still being
  looked up, and an incoming transfer found in the newest 12 blocks that is
  still confirming. An own payment that is in a block is History from then
  on, also with fewer than 12 confirmations, and so are failed, not sent,
  replaced and dropped payments.
- **Sent screen** (`WalletTxSentScreen`). After a send every coin shows the
  same screen: a badge for the outcome (sent, possibly sent, partly sent or
  not sent) in the colours of the theme, a headline, what happens next, and
  the Date, Amount, Network fee and Transaction ID rows with the recipient
  and the Total where they are known. After an Ethereum send from the form
  the currency line of the review is repeated under the Amount row.

## What is stored and where

| Data | Where |
|---|---|
| Phrase | Vault `WALLET` item, sealed under the per-wallet password |
| Section credential hash | Vault settings `eth._auth` |
| Display name, address, start block, journal marker, hidden tokens, last known amounts of hidden tokens | Vault settings `eth.<walletId>` (`nm`, `addr`, `sb`, `jx`, `ht`, `hb`) |
| Endpoints | Vault settings `eth._nodes` |
| THORNode settings | Vault settings `eth._thor` (`on`, `a`, `b`) |
| Fee baseline | Vault settings `eth._fee.<walletId>` |
| Display prices | Vault settings `ethPriceRates`, `ethPriceAt` |
| Send journal, history (with the catch-up block of each token that is behind, the last verified reading of each asset, the reference reading and the counted transfers of each token, the looked up incoming rows, the open windows of ETH readings and the named plain ETH receipts), swap journal | Per-wallet vault secrets `ETHJ`, `ETHH`, `SWAPJ` (`EthJournalStore`) |
| Block times of blocks with 12 confirmations | Per-wallet vault secret `ETHT` (`EthJournalStore`) |
| Last seen balance for the vault home | `WalletBalanceCache`, only for a wallet without its own password |

Nothing is written outside the vault. The hidden token list and its amounts move with the
wallet on a password change and is removed with the wallet. The vault home shows the last balance
that both sources agreed on only while the Ethereum section is unlocked and
never for a wallet with its own password, so for wallets made in the app it
shows none. While the section is closed the home shows one closed Ethereum row
whenever an Ethereum wallet exists, without a name, an amount or a value.

## THORChain swaps

Swaps through THORChain pay from ETH, DAI, USDT or USDC in one of the user's
Ethereum wallets or from BTC in the open Bitcoin wallet. Nothing else can be
paid from, and Monero is not part of swaps. The asset received is any asset
both THORNodes offer (see Destinations below), and it is paid out either into
one of the user's own wallets (ETH, DAI, USDT and USDC into an Ethereum
wallet, BTC into a Bitcoin wallet) or to an address the user enters by hand, by paste or
by QR code. Swaps are off by default and need two THORNode endpoints of
different operators.

- **Route.** Memo swaps only: the wallet calls `depositWithExpiry` on the
  THORChain Router v4.1 (`0xD37BbE5744D730a1d98d8DC97c42F0Ca46aD7146`) with the
  inbound vault, asset, amount, a memo built on the phone and an expiry. There
  are no aggregator contracts and no quote-supplied calldata. The newer router
  `0x00dc6100103BC402d490aEE3F9a5560cBd91f1d4` is refused as a destination but
  is not used for deposits.
- **Memo** (`ThorMemo`). `=:ASSET:DEST:LIM/1/0` with the affiliate fields
  appended when a fee applies. ASSET is the full pool name (`ETH.ETH`,
  `BTC.BTC`, or `ETH.DAI-0X...` and `ETH.USDT-0X...` with the full contract).
  When that does not fit, a token's contract is shortened to the longest tail
  of at least 10 hex digits that fits and matches exactly one pool on both
  nodes; the same rule serves tokens of other chains, with a tail of at least
  10 characters of the contract. A native asset has no shorter form, so a memo
  that does not fit is refused (`MEMO_TOO_LONG`); the phone never writes the
  nodes' short asset codes. DEST for one of the user's own wallets is the
  Ethereum wallet's address in lower case or a native SegWit (P2WPKH) address
  of a Bitcoin wallet, exactly as before. DEST for an entered address is the
  form `SwapAddress` returns for the chain (table below). LIM is the
  lower of the two quoted outputs reduced by the chosen tolerance (0.5, 1, 2 or
  3 percent, default 1), rounded down to 5 significant digits. The memo is
  checked against both THORNodes' memos (`ThorMemoParser.requireCompatible`)
  and must fit in 250 bytes from Ethereum and 80 bytes from Bitcoin.
- **Short memo assets from the nodes.** A node's memo may name a token by its
  chain and symbol only (`ETH.USDT`). That form is accepted only when exactly
  one pool on that node starts with that chain and symbol and that pool is the
  wanted one (`ThorMemoParser.nodeField`). A node may also name an asset by
  its short code; the accepted codes are pinned in `SwapAsset` (`r` RUNE, `b`
  BTC, `e` ETH, `g` ATOM, `d` DOGE, `l` LTC, `c` BCH, `a` AVAX, `s` BNB, `f`
  ETH on Base, `x` XRP, `tr` TRX, `o` SOL, `z` ZEC), and a contract tail from a
  node must be at least 10 characters and match exactly one pool. Any other
  asset field, and a destination that is not the same address, is a mismatch
  and ends the quote. The memo that is sent is always the one built on the
  phone.
- **Zerion fee** (`ThorAffiliate`, `ThorName`). 50 basis points (0.5
  percent). The memo names the receiver by the THORName `zerionproject` on a
  swap from ETH, DAI, USDT or USDC, and on a swap from Bitcoin when the whole memo
  with the name still fits in 80 bytes for the longest limit the app can
  write, with exactly the asset field the memo without a fee would carry
  (`ThorMemo.carries`, `LONGEST_LIMIT`). Pinned in the code: the name and its
  owner `thor1d4nqvdxlxp4altn8z7gcckt8mt3nqg4s445stw`, which is also the
  fallback address.
  - **Name check** (`ThorAffiliate.named`). The name is written into a memo
    only when it has just been seen to resolve. With every state read of a
    swap, both THORNodes are asked for `/thorchain/thorname/zerionproject` on
    the same isolation tag as the quote of that swap. Both must answer, the
    answers must be equal, the name must be `zerionproject`, the owner must be
    the pinned owner, and `expire_block_height` must be at least 100,800
    blocks (about one week) above the higher of the two heights the nodes
    report. The alias and the preferred asset are not pinned: the owner may
    change where the name pays out.
  - **The lookup never costs a swap** (`ThorClient.nameOrNull`,
    `Reader.readBriefly`). Each node is asked once, through a read that ends
    after 15 s as a whole (`TorHttp.getAnswerWithin`, the limit covers the
    connection, the handshake and the answer). There is no retry, and no
    answer, an error page or an answer that cannot be read all mean the
    fallback. When the first node gives no usable answer the second is not
    asked. Both lookups are made before the state reads, so the time they
    take is outside the 60 s a review stays fresh; the expiry is compared
    with the heights afterwards without another request. Confirm and the
    Bitcoin recheck look the name up the same way.
  - **Fallback, never a refusal.** When the check does not pass (no answer,
    not found, the nodes differ, another owner, expiring), a swap from ETH,
    DAI, USDT or USDC carries the pinned fallback address as before and a swap from
    Bitcoin carries no fee. A swap from Bitcoin whose memo has no room for the
    name carries no fee either; nothing else is shortened to make room, so a
    token whose name would have to be cut further than in the memo without a
    fee is swapped without a fee. The
    choice is made before the quotes are requested, so the quote request, the
    review, the swap fingerprint and the signed memo carry the same receiver.
  - **Node memo.** A node's memo is accepted only when its affiliate field is
    exactly the receiver the app chose, name or address, with the same basis
    points (`ThorMemoParser.requireCompatible`).
  - **At confirm.** Confirm and the Bitcoin recheck look the name up again.
    When the result would lead to another choice than the review was built on
    (the name stopped resolving, or resolves again), the step is refused with
    `REVIEW_AGAIN`, nothing is signed and the user gets a fresh review. A swap
    from Bitcoin with no room for the name is not affected by the state of the
    name.
  The review shows the fee and its percent, or that none is taken on this swap.
- **Maya.** A Maya route (`/mayachain`, fee address
  `maya1d4nqvdxlxp4altn8z7gcckt8mt3nqg4s4z2ua7`) is prepared and disabled; no
  code path uses it.
- **Two THORNodes** (`ThorEndpoints`, `ThorClient`). The default A is
  `https://gateway.liquify.com/chain/thorchain_api` (Liquify) and the default
  B is `https://thorchain.ibs.team/api` (the `ibs.team` operator). The user can
  replace either; the two must differ in URL and operator, and a swap from
  Ethereum also needs the Ethereum send endpoint to be of a third operator. URL
  rules are those of `EthEndpoint`. Each endpoint is read with its own
  isolation tag (`thor-a`, `thor-b`; status checks use `thor-status`).
  A request is tried up to 3 times, after waits of 1 s and 2 s, on the same
  tag; the name lookup alone is tried once. Unreadable THORNode settings
  switch swaps off until they are saved again.
- **A refusal is not an outage** (`ThorClient.refusal`). A quote or a name
  lookup answered with an HTTP status from 400 to 599 and a JSON object of at
  most 8 KB that holds a numeric `code` and a text `message` is a refusal by
  the network and is not tried again. When both nodes refuse a quote, the swap
  ends with `REFUSED` and the user is told that the swap network refused the
  request and nothing was sent. When one node refuses and the other quotes,
  that is a disagreement (`PRICES_DISAGREE`). The node's text is never shown
  and no decision is taken from it. No answer, any other status and any other
  body stay `UNREACHABLE` with the three tries. `TorHttp.getAnswer` returns
  the status with the body under the same response limits as `TorHttp.get`,
  which still takes status 200 only.

### Destinations: any offered asset, any address

- **Offered list** (`ThorCrossCheck.offered`, `ThorSwapService.destinations`).
  Read from both THORNodes each time a swap form opens. The list is held by
  that form and by the swap view model (`EthSwapViewModel`) until the next
  load or until the vault or the Ethereum section locks; nothing is stored,
  and each result reaches only the form that asked for it. An asset is
  offered when both nodes list the pool
  under the same name with status `Available` and without `trading_halted`,
  its name parses (`SwapAsset`), its chain is one of the table below and is
  running on both nodes, and, for a token on an EVM chain, its contract is 20
  bytes of hex. `THOR.RUNE` is added when the THORChain chain itself is
  running. A pool only one node lists, a staged pool and an unknown chain are
  left out. Nothing that is offered is disabled or greyed out: an asset that
  cannot be swapped to is not in the list. The form hides the asset being
  paid. When the list cannot be read the asset picker says so and offers only
  the five assets the app holds.
- **Asset picker** (`eth_swap_asset_picker`, `EthSwapScreens.openPicker`,
  `EthSwapNames.groups`). A full screen with a search field. Assets are
  grouped under their network: Bitcoin first, Ethereum second, the other
  networks by name; inside a network the assets the app holds come first,
  then the native coin, then tokens by symbol. The search matches symbol,
  network name, chain id, token standard and contract. While the offered list
  is being read, or when it could not be read, one line at the top says so;
  the list on screen is replaced in place when the answer arrives. The picker
  for the asset to pay is the same screen without the search field.
- **Naming** (`EthSwapNames`). One scheme in the whole swap flow (form,
  picker, review, result, history): the symbol, then a tag with the network
  name pinned in `SwapChain`, always, and a second tag with the token
  standard only where it is well known: ERC-20 for tokens on Ethereum, BEP-20
  on BNB Smart Chain, TRC-20 on Tron (`SwapChain.tokenStandard`). Native
  coins and tokens on other networks carry the network tag only. Screen
  readers hear "USDT on Ethereum, ERC-20". A token the app holds no wallet
  for also shows its contract, because two pools can share symbol and
  network: in a picker row, on the receive card of the form and in the
  review. The full pool identifier of every token is on the details screen
  of the review. The contract is shown in a short
  form on one muted line (`EthSwapNames.contractLine`): lower case with
  `0x` for a contract on an Ethereum-style network, the first 6 and the
  last 4 characters around an ellipsis (`0x7fc6…dae9`), always left to
  right. A contract on another kind of network keeps the case of the pool
  name. When two tokens in the offered list have different contracts that
  would give the same short form, each of them shows its whole contract
  instead, also while the filter hides the other one. A token whose
  contract looks like that of DAI, USDT or USDC at both ends always shows
  its whole contract. The form and the review compare with the list the
  open form offers (`Form.listed`).
  The spoken name of a row and the search are unchanged: a typed contract
  or pool name still finds the row.
- **Address checks** (`SwapAddress.check`). Run locally before any network
  request and again inside `ThorMemo.build`. The text is trimmed and must be
  ASCII letters and digits (Bitcoin Cash may carry its prefix).

  | Chain | Accepted | Written into the memo |
  | --- | --- | --- |
  | Bitcoin | P2PKH, P2SH, P2WPKH, P2WSH, P2TR on mainnet | Base58 as entered, bech32 in lower case |
  | Ethereum, BNB Smart Chain, Avalanche, Base | 20 bytes of hex, all one case or with a correct mixed-case checksum; not the zero address, a pinned router or a pinned token contract | lower-case hex |
  | Litecoin | `L` and `M` Base58 (also one that starts with `LTC1`: a text that is not valid bech32 for `ltc` is then read as Base58), `ltc1` SegWit version 0 | Base58 as entered, bech32 in lower case |
  | Bitcoin Cash | CashAddr P2PKH and P2SH, with or without `bitcoincash:`; no legacy Base58 | lower case without the prefix |
  | Dogecoin | Base58 versions `0x1e` and `0x16` | as entered |
  | Zcash | transparent `t1` and `t3` only | as entered |
  | Cosmos Hub | `cosmos1` with 20 bytes | lower case |
  | THORChain | `thor1` with 20 bytes that is not a module account of the network | lower case |
  | XRP Ledger | classic `r` address (no X-address, no tag) | as entered |
  | Solana | Base58 of exactly 32 bytes that is a point on the Ed25519 curve, is not a pinned program or token mint id and is not also an address of another format | as entered |
  | Tron | Base58 version `0x41` | as entered |

  Case-sensitive forms go into the memo byte for byte; `Checked.sameAs`
  compares a node's copy exactly for those and case-folded for the others.
- **Module accounts of the network.** The THORChain addresses of 18 pinned
  module names (`asgard`, `bond`, `reserve`, `thorchain`,
  `affiliate_collector`, `treasury`, `lending`, `rune_pool`, `tcy_claim`,
  `tcy_stake`, `trade`, `secured`, `fee_collector`, `distribution`, `gov`,
  `mint`, `transfer`, `wasm`) are derived in code as the first 20 bytes of
  SHA-256 of the name, bech32 with the prefix `thor`, and refused as an
  address of the network (`DESTINATION_NETWORK`).
- **Solana.** A wallet address is a point on the Ed25519 curve
  (BouncyCastle `Ed25519.validatePublicKeyPartial`); program derived
  addresses such as token accounts are not and are refused. Nine well-known
  ids that are not wallets (the system, token, token 2022, associated token,
  stake and vote programs, wrapped SOL and the USDC and USDT mints) are
  pinned and refused.
- **Address without a checksum** (`ThorSwapService.needsCaseCheck`,
  `confirmCaseChecked`). An entered, pasted or scanned EVM address written all
  in one case carries no checksum, so a typing mistake cannot be detected. The
  form asks for the same explicit confirmation as the send screen, and
  without it the quote is refused (`CONFIRM_NO_CHECKSUM`) before any request.
  The confirmation counts for one quote of that chain and address: the next
  quote request takes it whether that quote succeeds or not. It is dropped on
  lock, on sign-out of the wallet section and when the service closes. A
  sign-out of the section also drops a pending review, so a review made
  before the sign-out cannot be confirmed after signing in again.
- **Smart contract addresses.** For an entered address on Ethereum, when the
  swap pays from an Ethereum wallet, the code at the address is read through
  the Ethereum cross-check of that wallet before any request to the swap
  network. An address with code is refused (`DESTINATION_CONTRACT`), and a
  read that fails ends the quote. On BNB Smart Chain, Avalanche and Base, and
  for every swap from Bitcoin, the app has no source to read the code from;
  the review then says that the address could not be checked and that a
  payout to a smart contract address may not be credited. Confirm reads the
  code again through the same cross-check, after the swap network was checked
  again and before anything is authorized: an address that has code by then,
  delegated code included, is refused and the review is dropped, and a read
  that fails stops the confirm.
- **Not an address of the network** (`ThorCrossCheck.requireNotTheirs`). A
  destination equal to any inbound address or router either node reports for
  any chain, any vault address of any status, the quoted inbound address or
  router, or a pool's token contract is refused (`DESTINATION_NETWORK`), at
  quote and again at confirm.
- **QR codes** (`SwapQr`). The scanner of the transfer screens is reused. A
  code is taken only when it is a bare address or a URI whose scheme belongs
  to the chosen chain, and the address then passes the chain's check. An EVM
  URI with a chain id must name the chosen chain. A URI that carries a memo or
  tag key is refused with its own message. Each query key is percent-decoded,
  written in lower case and stripped of everything that is not a letter or a
  digit; a key that then contains `memo` or `tag`, or is `dt`, refuses the
  code, so `req-memo`, `memo_text` and `destination_memo` are refused like
  `memo`. Keys such as `amount`, `label` and `message` are ignored. A key that
  does not decode, and a query that is not `key=value` pairs, refuses the
  code. Paths,
  function calls and every other query key are never used: the amount is
  never read from a code. Pasted text goes through the same reader as a
  scanned code. Clipboard text of more than 1,024 characters is refused and
  never cut. The clipboard is read only when the user taps Paste.
- **The form** (`eth_swap_form`, `EthSwapScreens.openForm`,
  `openBitcoinForm`). A top bar (close, title, a clock that opens the swap
  history, options) and two cards. The pay card holds a pill with the asset
  to pay (a choice among the assets the wallet shows; fixed to BTC from a
  Bitcoin wallet), the amount, then the shared amount row (`amt_row`,
  `AmountRow`, described above) exactly as the send forms host it: the value
  of the amount directly under the typed amount with the unit switch at the
  end of that value line, the available amount, the percent chips and the
  note line; the name of the paying wallet closes the card. "Max" is offered
  for DAI, USDT and USDC only, where the largest amount is the whole balance; for
  ETH and BTC it depends on a fee the form does not know. The receive card
  mirrors that geometry: the pill of the asset to receive, which opens the
  asset picker, the amount the price preview expects (below) in the same
  type as the amount paid, a value line of the same height directly under
  it, and the recipient. Both amounts and both values start at the same edge
  of their card. An amount that is too long for its line is drawn in a
  smaller size, down to half (`EthSwapScreens.Fit`); the amount to receive
  is then cut in the middle. The title in the top bar shrinks the same way.
  Under the cards there is one rate line and one
  time line, and nothing else. Price tolerance and the text about swaps sit
  on the options screen. The one button at the bottom says "Review swap"
  when the form is complete; otherwise it is disabled and names what is
  missing (`EthSwapScreens.missing`): "Enter an amount", "Not enough ETH"
  (the symbol paid) when the amount is above a balance the form knows,
  "Choose a recipient", or "Enter the address". The form hands the service
  the same request as before for the same inputs.
- **Balances and prices that arrive later** (`Form.balances`,
  `Form.prices`). The form does not keep the balance it was opened with: the
  Ethereum wallet screen hands it every later reading of the spendable
  balances, and the Bitcoin wallet screen the amount it can swap after each
  scan (the view model stores that amount before it posts the balance). The
  available line, the percent buttons and the button at the bottom are read
  again, so funds that arrive while the form is open can be swapped without
  closing it. When a new price arrives while the amount is typed in the
  currency, the coin amount behind the same text changes; the form then
  reads the button again and asks for a preview of the new amount, so the
  preview and its refresh never run on the amount of an older price.
- **Another asset to pay** (`Payer.select`). Picking another asset to pay
  empties the amount field: a number typed for one asset, or as a currency
  amount, is never read as that many coins of the next asset. The currency
  mode stays on only when the wallet has a price for the next asset.
  Picking the asset already shown changes nothing.
- **Prices on the form.** Both wallet screens give the form only a price
  that is fresh enough for sending: the Ethereum wallet its fresh rates
  (`EthViewModel.Fiat.rates`, never the last known ones), the Bitcoin wallet
  the rates `PriceAge.forSend` lets through, which counts a price older than
  20 minutes as no price (`EthSwapScreens.bitcoinPrices`). Without such a
  price there is no value line, no currency mode and no conversion. The
  Bitcoin wallet reads the price again on every new rate, on a change of the
  currency or of the setting that shows values, and on every poll of the
  open wallet, so a price that grows old while the form is open is dropped
  within one poll; when the form opens without a fresh price the wallet asks
  for one the way the send form does.
- **Exchanging the two assets** (`Form.canFlip`, `Form.flip`). Between the
  cards sits a plain arrow. In the form of an Ethereum wallet it is replaced
  by a round button, "Switch pay and receive", while the asset to receive is
  one this same wallet shows and can pay (ETH, DAI, USDT or USDC of the wallet
  the form was opened from) and the asset now paid is offered as an asset to
  receive. A tap makes the asset paid the asset to receive and the other way
  round, sets the recipient to this wallet, which is the one recipient that
  needs no password check, and empties the amount; nothing is converted from
  the last preview, because that amount was an estimate and the field
  decides exactly what is paid. A new preview is asked as soon as an amount
  is typed. In every other case the button is absent and the plain arrow
  shows: an asset the wallet does not show, Bitcoin or an asset of another
  network as the asset to receive, and always in the form of a Bitcoin
  wallet, which can pay BTC only. The button changes no check: the review,
  the recipient check of other wallets and the hidden token rule run as
  before on the request the form then builds.
- **Rows that stack** (`EthSwapPairRow`). The recipient button with Paste
  and Scan, every label and value row of the review, the details and the
  result (`eth_sw9_row_pair`), and the two asset columns and the status line
  of a history row are pairs that sit side by side while every text in them
  is shown whole, and are stacked, the second under the first, as soon as
  one would be cut, broken inside a word or pushed off the row. At the
  largest font on a 320 dp screen the form, the review and the history
  therefore show every amount, asset tag and button label whole; the form
  scrolls and its button stays under the scrolling part
  (`EthSwapLargestFontTest`). The letters in the round asset badge have a
  size in dp, because the badge itself does not grow with the font.
- **Where it is paid out.** "Select recipient" lists the user's wallets for
  the asset when the app holds one; the list holds only wallets that show the
  token, and the hidden token rule below is unchanged. Its last entry,
  "Another address", works for
  every asset and is the only choice for assets the app does not hold. Paste
  and Scan switch to "Another address" when they deliver a valid address. When an
  entered address is the address of one of the user's own Ethereum wallets that
  hides the token, the swap is refused as it is for that wallet. The asset
  list and the wallet chooser are tracked like the other swap dialogs: they
  block screenshots and close when the vault or the section locks.
- **Own Ethereum wallet as recipient.** The swap takes the address of one of
  the user's Ethereum wallets only from a check made in this form. The wallet
  the form is opened from uses the address checked at its open and asks
  nothing. Picking any other Ethereum wallet asks "Password of wallet" with its
  name, derives its address with that password and compares it with the saved
  one (`ThorSwapService.checkWallet`); a wallet without a password is derived
  and compared without a prompt. Cancel, a wrong password or a mismatch leaves
  no recipient. The form from Bitcoin selects no Ethereum wallet by itself and
  asks the same way for every one. The checked address belongs to this form
  only and is never saved: it is dropped when the form closes, when another
  recipient or an asset the wallet does not show is picked, and when the
  Ethereum wallets or the vault lock. The service refuses an own Ethereum
  destination without such a check from the same unlock of the Ethereum
  wallets and never takes a saved address as a destination.
- **Review** (`eth_swap_review`, `EthSwapScreens.openReview`,
  `openBitcoinReview`). Before the password the review shows compact rows
  only: You pay and You receive (about), each with the asset and its tags,
  Minimum you receive, Network fee (for Ethereum the most the transactions
  can cost, for Bitcoin the fee of the deposit), Service fee when one
  applies, Time when the nodes give one, and Recipient. The recipient is the
  wallet name for one of the user's own wallets, looked up from the wallet
  the review itself names (`EthSwapScreens.recipientName`, and
  `EthSwapScreens.keptIn` for the wallet that keeps the record of a swap from
  Bitcoin to an entered address), never from what the form last asked for,
  and for an entered address
  the whole address in a monospace face, never shortened, under a label that
  says the user entered it. For an asset the app does not hold the expected
  and minimum amounts show 8 decimals, or the pool's `decimals` when both
  nodes give the same value below 8; they are then rounded down for display
  only, and the memo limit and every check keep the 1e8 values. Warnings
  show only when they apply, one line each: an entered address (the payout
  cannot be brought back), an address whose contract code could not be
  read, low liquidity, and the warnings of the send plan (a high fee, fee
  sources that differ). The countdown and every confirmation, password and
  retype step are unchanged.
- **Details** (`eth_sw9_details`, `EthSwapScreens.openDetails`). One
  "Details" button on the review opens a second screen with everything the
  review showed before: the liquidity, outbound and Zerion fee and the total
  in percent, the network fee per transaction and its total, the route, the
  expiry, the receiving address in full (also when the review shows a wallet
  name), a token's pool identifier, the deposit address, the router or the
  memo of a Bitcoin deposit, the long text of each warning that applies and
  the notes about approvals, streaming and the swap network. It blocks
  screenshots and closes with the review.
- **Result** (`eth_swap_result`). The title and one line about the outcome,
  the date, the amount paid, the network fee, the transaction IDs with copy,
  then what is received (about) with the asset and its tags and the
  recipient address. A second button opens the swap history.

### Price preview on the form (`ThorSwapService.preview`, `EthSwapPreviewer`)

- **What it is.** Display only. While the user fills in the form, the
  receive card shows the amount the swap network expects to pay out,
  prefixed with the sign for "about", the rate line and the time line. No
  check of the review is skipped or relaxed because of it: the review still
  reads the state of both nodes, runs every check below and requests its own
  quotes.
- **Request.** `GET /thorchain/quote/swap` with `from_asset`, `to_asset`,
  `amount`, the streaming interval and quantity the app always uses, and
  the Zerion fee of 50 basis points (`ThorAffiliate.forSwap`): by the pinned
  fee address for a swap from ETH, DAI, USDT or USDC, and by the name
  `zerionproject` for a swap from Bitcoin, which is how such a swap carries
  the fee when the name resolves and fits in the memo. The preview does not
  look the name up; when a node refuses the request with the name, both
  nodes are asked once more without a fee. A swap from Bitcoin that ends up
  without a fee therefore pays out slightly more than the preview showed.
  There is no `destination`, no tolerance and no refund address in the
  request, so the nodes learn the asset pair and the amount typed, and
  nothing about the recipient or the wallet. The
  request goes to the same two THORNodes over Tor under the same isolation
  tags as the other swap requests of that wallet (`EthTorIsolation.THOR_A`
  and `THOR_B`), one attempt each with the short read (`readBriefly`). No
  other host is contacted.
- **Agreement** (`ThorPreview.agreed`). Both nodes must answer and their
  expected amounts must lie within 150 basis points of each other, the same
  bound the review uses (`ThorCrossCheck.AGREEMENT_BPS`); the lower amount
  is shown with its fee total, the longer time and the higher recommended
  minimum. One answer, a refusal or a disagreement shows no amount.
- **When it asks** (`EthSwapPreviewer`). 700 ms after the last change of
  amount, asset to pay or asset to receive. While the input stays the same,
  the price is read again 30 seconds after each answer, also after a failed
  one, so the amount on screen is at most about half a minute old when the
  user taps "Review swap". That happens only while the form is in front: its
  dialog is showing and its window has the focus. With the review, the asset
  picker or any other dialog on top, with the screen off or the app in the
  background, nothing is asked and no timer stays pending; the read that was
  skipped is made once when the form is in front again, and the old amount
  is hidden behind the progress wheel until the answer is there. A change
  of the input, an empty amount, the close of the form and the lock of the
  vault end the repeating. Only one request is on its way at a time. Each
  request has a
  ticket; an answer is shown only when its ticket is the one waiting and
  its pair and amount are the ones on the form, so a late answer for an
  earlier input is dropped. The view model runs previews on their own
  single thread, skips a request that a newer one has replaced before it
  starts, and posts nothing after the vault locked or the form closed
  (`EthSwapViewModel.preview`, `dropPreviews`). A preview never shows the
  busy state and never blocks the form.
- **On screen.** A small progress wheel next to the amount while waiting.
  On failure one line, "No price right now. Tap to try again.", and the form
  stays usable: the review button does not depend on the preview. When the
  amount is below the minimum the nodes recommend, one line says so with
  that minimum, rounded up to the decimals of the asset paid
  (`EthSwapPreviewer.shownMinimum`), so the number shown is never itself
  below the minimum; this rounding is for the line only. The value under
  the amount comes from a price the wallet
  already holds for the asset received (ETH, DAI, USDT, USDC or BTC); for other
  assets it is derived from the value paid, reduced by the share the nodes
  report as fees, and it is left empty when the wallet holds no price for
  the asset paid either. No price is requested for the preview.
- **An amount under the minimum** (`ThorPreview.refusedAsTooSmall`). The
  nodes refuse a preview of an amount below their minimum instead of
  answering it. A refusal counts as "too small" only when its body is a
  JSON object whose `code` is 3 and whose `message` holds the text
  `amount less than min swap amount` or the key
  `recommended_min_amount_in`. The minimum is read from the message only in
  the exact form `(recommended_min_amount_in: N)` with N of 1 to 24 digits,
  found exactly once, and only when N is above the amount asked; anything
  else leaves the minimum unknown. Both nodes must refuse this way: one
  such refusal next to an answer or to another refusal is a disagreement
  and shows the general failure line. With a minimum from both nodes the
  receive card says "Below the swap minimum of about X" with the higher of
  the two; when either is unknown it says "Amount too small". The number is
  shown and nothing else: it enters no request and no check. The review
  treats the same refusal as a refusal, as before.

### Checks before review (`ThorCrossCheck`, `ThorRouter`)

- **Order** (`ThorCrossCheck.ready`). The state of both nodes (inbound
  addresses, mimir, last block, vaults, pools) and the name lookup are read
  and checked first: halts, heights, pool state, size, the destination not
  being an address of the network, and whether the memo the app would sign
  fits with the longest limit it can write. The quotes are requested only
  when the pair may run. A halted or paused chain, a closed pool and a memo
  that cannot fit are answered without any quote request.
- Both endpoints differ in URL and operator.
- No halt: the inbound address of the chain is not halted or paused, and mimir
  shows no global, trading, chain, signing or solvency halt for either chain
  (`ThorMimir`), on both nodes. This covers the chain paid from and the chain
  paid out on. A global trading pause on any inbound record stops every
  chain. Mimir keys of up to 256 characters are read. Any key that starts
  with `HALT` and the chain's name and has a value other than 0 halts that
  chain, and so does a solvency halt of one vault for that chain
  (`SOLVENCYHALTVAULT-<key>-<CHAIN>`). Four keys stop every pair when their
  value is anything other than 0, whether it is 1 or a block height:
  `HALTTRADING`, `HALTSIGNING`, `HALTCHAINGLOBAL` and `HALTTHORCHAIN`
  (`ThorMimir.globalHaltKeys`). `NODEPAUSECHAINGLOBAL` stops every pair while
  the height that node reports is below its value.
- The asset to receive is supported, is not the asset paid, and the checked
  address belongs to its chain.
- Block heights of the two nodes are within 20 (about two minutes). The gap
  guards against one node serving old state. Every decision needs both nodes
  to say the pair may run, so a fresh halt is still seen through the fresher
  node, and the quotes carry their own expiry.
- The quoted inbound vault is an active vault (not retiring) on both nodes,
  and none of its keys is marked `COMPROMISEDVAULT` in mimir on either node.
  A vault entry that a node lists without its `pub_key` cannot be matched
  against those marks and is not accepted from that node.
  From Ethereum it has no code on Ethereum. From Bitcoin each of the two
  quoted inbound addresses must be a valid Bitcoin address in lower case that
  both nodes list under an active vault for Bitcoin. The network moves the
  address in `inbound_addresses` between its active vaults, so a quote may
  name another active vault than that record; a retiring or inactive vault is
  never accepted. The deposit pays the vault of the first node's quote.
- From Ethereum, the router is the same in both quotes and both inbound
  records, is on the allowlist, and its code hash read through the Ethereum
  cross-check equals the pinned hash
  `7f7ad48242b36385bc30ce3e3be2347d6954dd2e0fe872e05be8383db74768cc`. From
  Bitcoin no router is used.
- The two expected outputs are within 150 basis points of each other; the lower
  one is used. Total fees are at most 500 basis points, and the fee asset is
  the target pool. With a Zerion fee, the quoted affiliate fee must be at most
  1.1 times 50 basis points of the gross output; from Ethereum it must also be
  above 0, from Bitcoin a node may report 0 for a very small amount and that
  passes. Without a Zerion fee it must be 0.
- The amount meets both nodes' recommended minimum and is above their dust
  limits. This is checked before the price agreement and the fee share, so an
  amount that is too small is answered as below the minimum and not as fees
  that are too high. The pool paid from and
  the pool paid out from are `Available` and not `trading_halted` on both
  nodes, and the swap is at most 5,000 USD or 1 percent of the smaller pool.
  The value in USD comes from the price both nodes give, so a second limit
  that no node can move is compiled in, in units of the asset paid from
  (`ThorCrossCheck.coinLimit1e8`): 0.25 BTC, 5 ETH, and 5,500 of DAI, USDT or
  USDC.
  `trading_halted` closes a pool in every direction, also for swaps between
  the user's own wallets.
  A swap to `THOR.RUNE` uses one pool only, so the pool paid from alone sets
  the 1 percent limit.
- Each quote's expiry lies between 5 and 20 minutes ahead; the deposit uses the
  earliest of both quotes and 15 minutes from now.
- These checks, the 150 basis point agreement, the tolerance, the fee and
  minimum rules, the 5,000 USD or 1 percent size limit and the compiled limit
  per asset apply in every direction, including to and from Bitcoin.

### Review, approval and deposit

- **Minimum.** The review shows the worst-case minimum the user receives:
  `limit - ceil(50 / 10000 x (limit + 2 x outbound fee))` when a Zerion fee
  applies (`SwapPlan.minimumOut`), and the limit otherwise.
- **Swap fingerprint** (`SwapPlan`). SHA-256 with the domain
  `ZERION:SWAP:THOR:v1` (format version 2) over route, both wallet ids, sender,
  pools, amounts, destination, memo, vault, router, expiry, limit, lower output,
  outbound fee, both endpoints and the affiliate fee. It is carried inside the
  Ethereum send plan and its fingerprint, so `EthSendGate` binds it to the
  signed transactions. There is no separate swap gate.
- **Approval.** For a token, the existing allowance is read. Equal to the
  amount: no approval. Otherwise one approval of exactly the amount, after an
  approval of 0 when USDT has a nonzero allowance. `ThorRouter.checkPlan`
  decodes every step and requires the exact vault, asset, amount, memo, expiry
  and value, at most two approvals, the router as spender and the last approval
  exact.
- **One at a time.** A swap is refused while any earlier transaction of that
  wallet is unmined (`UNMINED_BEFORE_SWAP`).
- **Confirm** (`ThorSwapService.confirm`). The review must be at most 60 s old
  and more than 60 s from its expiry, and the screen closes it at whichever
  comes first. Confirm waits until 12 s after the first read, requires the same
  endpoints, reads both nodes again (pools included) and requires the higher
  of the two heights to be above the higher height of the review and the two
  to be within 20, the vault and router to be unchanged,
  both chains still running, both pools still `Available` and not
  `trading_halted` on both nodes, a shortened contract tail still unique, the
  name check leading to the same fee receiver as at the review, and
  the destination still not an address of the network. An entered Ethereum
  address must still have no code. For an own Ethereum wallet the checked
  address must still come from the same unlock of the Ethereum wallets and
  still equal the saved address, or the swap is dropped before signing. It then
  authorizes, writes a `PREPARED` swap record with the transaction hashes, and
  sends through the Ethereum journal.
- **Heights at confirm.** One node may answer from a backend a few blocks
  behind, or lower than its own earlier answer, so a node's own height is not
  required to grow. The network that stopped producing blocks is still
  caught: confirm runs at least 12 s after the first read, and by then the
  higher of the two heights must be above the higher height the review saw.
  Equal heights, and both nodes reporting lower heights, are refused
  (`CHAIN_STALLED`).

### Swaps to Bitcoin

- **Destination.** The user picks one of the Bitcoin wallets. The address is a
  fresh native SegWit receive address of that wallet, one index above the
  highest receive index it has used or shown; for a wallet that is not open its
  phrase is read with its password, if it has one, only to derive that
  address and is wiped after. When the user confirms the swap, the wallet's
  receive index is raised past that address so it is not shown again.
- **Deposit.** The same router deposit as an Ethereum swap, with the 50 basis
  point Zerion fee, a memo of at most 250 bytes and LIM in satoshis.

### Swaps from Bitcoin (`BtcWallet.planSwapDeposit`, `signDeposit`)

- **Needs.** The open Bitcoin wallet with a finished scan (the deposit is
  planned from the cached scan only, so no network call runs under the wallet
  lock), the unlocked Ethereum section for the target wallet and that
  wallet's address checked in the swap form (see "Own Ethereum wallet as
  recipient").
- **Fee rate.** THORChain's ask is the highest of both nodes' quoted
  `recommended_gas_rate` and both Bitcoin inbound `gas_rate` values in sat/vB;
  it must be above 0 and at most 100 sat/vB, or the swap is refused. The
  deposit pays the higher of that ask and the wallet's normal rate, never more
  than 100 sat/vB, and is refused if its fee is below the ask for its size.
- **Deposit build.** One transaction with the vault payment, a change output
  to the wallet's next change address when the change is above 294 sat (else
  it goes to the fee), and one `OP_RETURN` output with the memo (2 to 80
  bytes). Inputs are confirmed, unheld coins only; strict privacy refuses a
  deposit that joins coin clusters; Payjoin is never used. Every input has
  sequence `0xfffffffe`: the deposit signals no replacement, and as its change
  is held (below) the wallet never builds a child on it, so it is neither
  replaced (RBF) nor sped up (CPFP).
- **Zerion fee.** A swap from Bitcoin carries the name `zerionproject` with
  50 basis points when the name check passes and the memo with it fits in 80
  bytes without cutting the asset name (short destinations such as XRP,
  Dogecoin, legacy Litecoin, transparent Zcash and TRX). Otherwise it
  carries no affiliate fields, the
  quotes must show an affiliate fee of 0, and the review says that no fee is
  taken.
- **Review.** The review fingerprint is SHA-256 with the domain
  `ZERION:BTC:SWAPREVIEW:v1` over the ordered transaction fingerprint and the
  swap fingerprint. A single-use gate (`SwapDepositGate`) releases only that
  deposit, once, for the same wallet, and is cleared on lock, wallet change
  and cancel.
- **Confirm.** The Bitcoin wallets' PIN or password is checked, then the
  swap is checked again (`ThorSwapService.recheckBitcoin`): at most 60 s after
  the quote and more than 60 s before its expiry, at least 12 s after the first
  read, same endpoints, the higher height above the review's and both
  within 20, the same vault
  still active on both nodes, the same fee receiver by the name check, and
  the paying rate at or above the checked ask and both nodes' current inbound
  rate. The checked address of the target wallet must still come from the
  same unlock and equal its saved address, both at this check and again
  before the record is written. A `PREPARED` swap record with the deposit
  txid is then written to the
  target Ethereum wallet's swap journal, and only then is the deposit signed
  and broadcast.
- **Outcome.** A broadcast that a server took is `SENT`. An unclear answer,
  any refusal by the server (fee, invalid or any other reason; a lying server
  could refuse and still pass the deposit on), or any error after which the
  wallet may have broadcast, is `UNCLEAR`: the pending record stays possibly
  sent with everything held, and the screen says the deposit may still go
  through. Only a deposit of which no byte reached any server (the wallet
  closed, the record could not be written, or no connection opened) is
  `NOT_SENT`. A failure to store the outcome leaves the record `PREPARED` with
  its txid, and the screen says the status updates later. A refused normal
  Bitcoin send still fails at once.
- **Held until 2 confirmations.** While the deposit has fewer than 2
  confirmations, its inputs and all of its outputs are held: they are not in
  the spendable balance, the send maximum or the swap maximum, and no send,
  Payjoin or swap can use them. A deposit is never marked failed from missing
  inputs, a missing history entry or a "not found" answer, on any number of
  servers or for any time. It is marked failed only when a different
  transaction that spends one of its inputs has 2 confirmations; its swap then
  becomes `NOT_SENT`.
- **Stop waiting.** After one hour, while a fresh scan shows all its inputs
  unspent and the server that took it no longer has it, the user can stop
  waiting for a deposit, after a warning that the swap may still go through.
  Its coins become spendable again, and its swap record becomes `UNCLEAR`,
  stays open and is still checked.
- **Late confirmation.** If a released or failed deposit later shows 2
  confirmations, it settles, and its swap record moves back to `SENT` from
  `PREPARED`, `NOT_SENT` or `UNCLEAR` and follows the normal status path.

### Swap journal and status

`SwapJournal` (record `SWAPJ`, at most 200 records, closed ones pruned first)
moves through `PREPARED`, `SENT`, `NOT_SENT`, `UNCLEAR`, `OBSERVED`,
`SWAPPING`, `OUTBOUND`, `CHECKING`, `COMPLETED` and `REFUNDED`. A swap from
Ethereum is recorded in the source wallet's journal, a swap from Bitcoin in the
target Ethereum wallet's journal. A swap from Bitcoin to an entered address has
no target wallet: the user picks an Ethereum wallet in the form to list it in,
and its record is written there before the deposit is signed, exactly like the
record of a swap into that wallet. When its outcome is stored, the record is
found again by its id in the Ethereum wallets' journals; a journal that cannot
be read is skipped and the search goes on. A journal whose records all pay into one of
the user's own wallets is written in format 1, byte for byte as before. As
soon as one record pays to an entered address or an asset the app does not
hold, the journal is written in format 2, which stores the full pool name of
the asset to receive and an empty target wallet id for an entered address;
both formats are read. Format 3 is format 2 with one more text field at the
end of every record, the amount paid out (digits, or empty when unknown). A
journal is written in format 3 only while at least one of its records holds
such an amount; without one its bytes are those of format 1 or 2 as before.
All three formats are read, a paid-out amount on a record that is neither
`COMPLETED` nor `REFUNDED` is refused as unreadable, and a build without
format 3 cannot read a journal that holds one. A refunded record may hold
an amount since the part paid before a refund is stored (below); format 3
was not in any released build before that, and a format 3 journal without
such a record reads as before. **USDC in the journal.** The asset paid is
stored by its name, so a record that pays USDC is written with the name
`USDC`; format 1 also stores the asset received by name. Formats 2 and 3
store the asset received by its pool name, and a build from before USDC was
a swap asset of the app stored a swap to USDC on Ethereum there as an asset
the app does not hold, with its amounts in the network's unit of 8 decimals.
To keep those journals correct, formats 2 and 3 keep that unit for the
expected, minimum and paid-out amount of a swap that receives USDC on
Ethereum: they are multiplied by 100 when written and divided by 100,
rounded down, when read, so the record in memory is in USDC's own unit of 6
decimals like every other asset the app holds. Format 1 stores them in the
own unit. A build from before this change reads a format 2 or 3 journal with
a swap to USDC to an entered address as before; it cannot read a journal
that names `USDC` as the asset paid, or as the asset received in format 1,
and then reports a storage failure for the swaps of that Ethereum wallet
(no history, no new swap, no status check) without writing anything, until
a build with USDC reads the journal again. For a swap to an entered address `COMPLETED` is shown
as sent out by the swap network: the app knows that the network reports the
outbound transaction and does not claim that it arrived. Status is checked when the user taps Check status
in the swap history: a mined cancel or a failed deposit of an Ethereum swap
marks the swap not sent locally; otherwise both THORNodes are asked for
`/tx/status`, a disagreement shows `CHECKING`, and a speed-up of an Ethereum
deposit is followed by its new hash. **The user's payout**
(`ThorSwapService.payouts`). A finished swap can list several outbound
transactions with the same `OUT:` memo: a swap that carries a service fee
pays the fee first, in RUNE to a THORChain address with a transaction ID of
zeros, and then the user. The status keeps every `OUT:` and `REFUND:` entry
in the order given (at most 32, more is refused as unreadable). The user's
payout is the entry whose one coin is the asset the swap was to receive and
whose `to_address` is the address the swap was to pay to (compared the way
the address check normalises it); every other entry is ignored, whatever it
is. When the user receives RUNE, the fee payout and the user's payout have
the same asset and the address alone decides. Both nodes must give the same
entries in the same order (same transaction IDs, same refund marks) and the
same entries must match on both, otherwise the swap shows `CHECKING`. A swap
becomes `COMPLETED` only when the nodes report the outbound as signed and at
least one entry matches; while none matches, for example when only the fee
payout is listed, it stays `OUTBOUND`. The payout transaction ID is stored
only when exactly one entry matches, and an ID of zeros, as a payout in RUNE
can carry, is never stored or shown: the history then has no payout ID line.
A refund (a `REFUND:` memo or a planned refund) is `REFUNDED` as before; it
stores the ID of the refund transaction, never a payout ID, and the history shows
that ID under the plain label "Transaction ID" (`EthSwapHistory.outIdLabel`),
not under the payout label. **Paid-out amount**
(`ThorSwapService.paidOut`). When a status check moves a swap to `COMPLETED`,
the amount paid out is stored with the record if exactly one entry matches
as described above and both nodes give the same amount for it. The amount
must also lie between half and twice the amount expected, as a guard against
a wrong unit. If any of this fails, for example when two entries match,
nothing is stored and the swap is still `COMPLETED`. A payout of another
asset or to another address is never stored. **A part paid out before a
refund.** A swap can pay out a part and refund the rest; its status then
holds an `OUT:` entry next to the `REFUND:` entry and the swap is
`REFUNDED`. When a status check moves a swap to `REFUNDED` and exactly one
entry that is not a refund matches the asset and the recipient address as
described above, with the same amount on both nodes, that amount is stored
with the record. The stage stays `REFUNDED` and the stored ID stays the ID
of the refund. The amount may be at most twice the amount expected; the
lower limit of half the expected amount does not apply here, because a part
is below the expected amount by nature. A refund with no such entry, with
two of them, with nodes that differ, or with a refund entry in the wanted
asset to the recipient stores no amount. This was built from the documented
shape of the status answer and tested against that shape; it has not been
seen on the live network.
The amount is kept in the unit of the expected amount. Only open swaps are checked, so a
record is rewritten only when its own swap is refreshed, and a swap that
completed before this was added keeps no paid-out amount. Swaps from Bitcoin are also updated from
the Bitcoin wallet after each of its scans while the Ethereum section is open,
as described above; an Ethereum wallet whose journal cannot be written is
retried on the next scan without holding up the others. "Check status" in the
history of a Bitcoin wallet (`ThorSwapService.refreshBitcoinStatus`) checks
every Ethereum wallet that keeps an open swap from that Bitcoin wallet; a
wallet whose check fails, for example one without a stored address, is
skipped and the others are still checked. Swaps that are switched off or a
missing second source are still reported, and nothing is read once the
section has closed.

**Swap history** (`EthSwapHistory`, `eth_sw9_history`). A full screen that
blocks screenshots and closes with the wallet. It opens from the clock in the
top bar of the swap form, from "Swap history" in the wallet settings sheet of
an Ethereum wallet and of a Bitcoin wallet, and from the result screen of a
swap. An Ethereum wallet lists the records of its own journal. A Bitcoin
wallet lists the records that pay from it, collected from the journals of the
user's Ethereum wallets (`ThorSwapService.bitcoinRecords`); that needs the
Ethereum wallets to be open, and the screen says so when they are not. The
history adds no record of its own; the one thing stored for it is the paid-out
amount of a completed swap, or of the part paid before a refund (format 3
above).

Each row shows the asset paid and the asset to receive with their tags, the
amount paid, the amount to receive, a status and the date. A completed swap
with a stored paid-out amount shows that amount without the sign for
"about", and its detail labels it "Paid out": it is what the swap network
reports as sent, not a reading of the receiving address. Every other swap
shows the expected amount with the sign for "about"; a swap that was not
sent or was refunded shows no amount to receive. The detail of a refunded
swap with a stored paid-out amount shows that amount under "Paid out" next
to the stage "Refunded" (`EthSwapHistory.paidWithRefund`); its row in the
list is unchanged. The status groups the
stored stage and never says more than it:

| Status | Stored stage |
| --- | --- |
| Waiting for deposit | `PREPARED`, `SENT` |
| In progress | `OBSERVED`, `SWAPPING`, `OUTBOUND` |
| Completed (to an entered address: sent out by the swap network) | `COMPLETED` |
| Refunded | `REFUNDED` |
| Failed | `NOT_SENT` |
| Unclear | `UNCLEAR`, `CHECKING` |

A tap opens the detail of one swap: what was paid and what is expected, the
exact stage in the words used before (for example "Seen by the swap network"),
the date, the recipient address, every deposit transaction ID and the payout
transaction ID once the nodes report one, each with a copy button, and "Check
status" while the swap is open. "Check status" is also in the top bar of the
list. A refresh replaces the rows in place and updates an open detail.

**Which list a history shows** (`EthSwapViewModel.Records`,
`EthSwapHistory.Asked`). The swap view model is shared by the Ethereum and
the Bitcoin wallet screens. Every list it posts names the wallet it was read
for, whether that is a Bitcoin wallet, and the number of the request that
asked for it; a list that cannot be read arrives the same way with its
reason, not through the shared error channel. A screen remembers the number
of its own latest request and takes only that answer, and only while the
wallet it names is the one in front. The request is forgotten when the
history closes, when the Bitcoin wallet screen goes back to its wallet list
(which also closes the swap form and the history) and when the screen is
destroyed. So a late answer for another wallet, an answer that arrives after
the history was closed and an unrelated failure never open, replace or block
a history. The list posted after a swap was sent belongs to no request and is
not shown; the result screen asks for the history itself.

### Not done yet

- Status checks while the swap screen is open; status is read on Check status
  only.
- The paid-out amount of swaps that completed before it was stored.
- The status answer of a swap that was partly paid out and partly refunded
  checked against the live network; the stored part is built from the
  documented shape only.
- The status answer of a refund and of a payout in RUNE checked against the
  live network. The shape of a completed swap was compared with three
  finished swaps there, one without and two with fee payouts; an answer in
  another shape stores nothing, and a completed swap whose payout entry
  cannot be matched to the recipient address stays "Paying out".
- The button that exchanges the two assets for pairs that involve a second
  wallet or Bitcoin.
- A Zerion fee on swaps from Bitcoin whose memo has no room for the name.
- Reading contract code on BNB Smart Chain, Avalanche and Base.
- Maya.
- Paying from any asset other than ETH, DAI, USDT, USDC and BTC, and Monero
  in any direction.
- An address book, amounts from QR codes, destination memos or tags, XRP
  X-addresses, shielded Zcash addresses and Litecoin MWEB addresses.
- A swap from Bitcoin to an entered address when the vault holds no Ethereum
  wallet to list it in; the form says what is missing and what to do.
