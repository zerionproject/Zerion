# Monero native (wallet2_api) Android build - provenance & reproducibility

This is the supply-chain gate for the XMR native library `libzmonero.so`, the
Monero counterpart to `src/main/cpp/PROVENANCE.md` (native Argon2). The library
moves funds; it must be built from pinned official Monero source, with recorded
hashes, and never replaced by an opaque prebuilt download.

## What is built

- `libzmonero.so` for `arm64-v8a` and `armeabi-v7a`: the minimal JNI wrapper
  (`jni/zmonero.cpp`) statically linked against **official Monero's**
  `wallet_api` and its dependencies. No unofficial fork and no prebuilt Monero
  binary is used; everything is compiled from source inside the pinned
  container.
- The JNI surface is the small, auditable set in `jni/zmonero.cpp`
  (create/restore/open/close, seed, address/subaddress, init-with-Tor-proxy,
  refresh/heights/synchronized, balance, prepare/commit, validate). Monero's own
  audited code performs all key handling, scanning, ring signing and transaction
  construction.

## Pins

| Component | Pin |
|---|---|
| Monero | tag `v0.18.5.5`, commit `618450bc6b3c9fc87f82156c9b6153f6af00b814` (tag object `92b033f6233141c2e58040183a9a44b9767758d0`, signed with the key `8777AB8F778EE89487A2F8E7F4ACA0183641E010`; how it was checked is in the accepted hashes section) |
| OpenSSL | `3.5.9` (LTS; openssl.org source tarball, SHA-256 `603f5602e2eef00d77fbd429d34dcd5822bb301757a1bc9cdb24c670f1eb859a`, identical on openssl.org and the GitHub release asset with its published `.sha256`; its `.asc` signature verifies with subkey `C46ED3F2CBEFDA1FDAADA44264ED7B1DCCE71CB2` of the OpenSSL signing certificate `B146647E45A7B33947AB226B2A2C87D161692D40`, the trust anchor named on openssl-library.org/source) |
| expat | `2.11.0` (SHA-256 `e4fad0deffe151dbb4ba23226211a4c607765bebfbe02772db3644a928482777`, identical from the GitHub release asset and the SourceForge mirror; its `.asc` signature verifies with subkey `CB8DE70A90CFBF6C3BF5CC5696262ACFFBD3AEC6` of Sebastian Pipping's key `3176EF7DB2367F1FCA4F306B1F9B0E909AF37285`) |
| unbound | `1.26.3` (SHA-256 `9a5d920d9bfbfda561a9e14fad286f3d76906d037c5a152c75c895539da5df04`, equal to the `.sha256` file on nlnetlabs.nl; its `.asc` signature verifies with the NLnet Labs release key `231018690C4D903EF419146AA144323DEAACDF45`, which carries a certification by W.C.A. Wijngaards' key `EDFAA3F2CA4E6EB05681AF8E9F6F1C2D7E045F8D`, the key that signed the 1.22.0 tarball pinned before) |
| Boost | `1.84.0` (archives.boost.io) |
| libsodium | `1.0.19` |
| Android NDK | r27b (== Android Studio `ndkVersion 27.1.12297006`) |
| Base image | `debian:bookworm-20250630-slim` pinned by digest `sha256:6ac2c08566499cc2415926653cf2ed7c3aedac445675a013cc09469c9e118fdd`; apt from the 2026-09-21 snapshot |
| Android API | 24 (the NDK platform the library is built against; the app's minSdk is 29) |
| ABIs | arm64-v8a, armeabi-v7a |

The build records the SHA-256 of every downloaded source tarball to
`out/<abi>/SOURCES.sha256`, the NDK zip hash to `/opt/ndk.sha256`, the Monero
`git rev-parse HEAD` (asserted equal to the pinned commit, build aborts on
mismatch), and the SHA-256 of the produced `libzmonero.so` to
`out/<abi>/libzmonero.so.sha256`. First-observed values are recorded below and
become the expected gate on subsequent builds.

## Build flags relevant to security / compatibility

- `-DUSE_DEVICE_TREZOR=OFF`: no hardware-wallet transport. Monero's build has
  no switch to leave unbound out: its common library links `libunbound` for
  OpenAlias, update and checkpoint lookups, so unbound is compiled from the
  pinned tarball above and linked statically. expat is compiled only because
  unbound's configure step asks for it; no expat code ends up in the library.
  No call the app makes reaches the resolver (see "DNS resolver in the
  library" below), every daemon address is validated as an onion, an IP
  literal, or a hostname handed to Tor unresolved (Direct mode: resolved by
  the device) before it reaches the wallet, and OpenSSL, unbound and expat
  are kept at maintained versions. The shim passes `use_ssl=false`, but
  the pinned wallet API does not forward it
  (`WalletImpl::doInit` ignores the flag and `wallet2::init` defaults to SSL
  autodetect), so the daemon connection attempts a TLS handshake whose
  verify callback accepts an unverified certificate, and a remote node's
  certificate is parsed by the bundled OpenSSL. TLS therefore authenticates
  no daemon: an onion node is authenticated by Tor, a node on a private
  address needs no confirmation (Tor does not connect to it, so it works
  only in Direct mode), and an own or custom node given as a public IP
  address or hostname, which a Tor exit relay could impersonate, is not used
  unless the user accepted a warning saying so for that node
  (`XmrNodeConfig.isAllowed`; see `docs/XMR_ARCHITECTURE.md`). IP literals
  are parsed by the app without a resolver and a malformed numeric address
  is refused, so it never reaches a resolver as a hostname. Every Tor-mode daemon address (the vetted
  set, custom nodes and the own node) is handed to the SOCKS proxy unresolved,
  so Tor resolves it remotely and no local DNS query is made. The one exception
  is the explicit Direct mode, which the user must acknowledge as
  reduced-privacy: a Direct node given as a hostname is resolved by the
  device's own resolver (`XmrNode.requiresLocalDns()`), and the
  acknowledgement text says so.
- `-DSTATIC=ON -DBUILD_TESTS=OFF`: fully static link into a single `.so`.
- `-Wl,-z,max-page-size=16384` (arm64): 16 KB-aligned LOAD segments for Android
  15+ 16 KB page-size devices. armeabi-v7a is 32-bit (4 KB pages, not subject to
  the rule). The alignment is verified with `llvm-readelf -l` on the packaged
  release APK, the same gate BTC's native libs pass.

## Reproduce

```
cd packaging/monero-android
docker build -t zerion-monero-build:v0.18.5.5 .
./docker-run.sh arm64-v8a
./docker-run.sh armeabi-v7a
# artifacts: out/<abi>/libzmonero.so (+ .sha256, SOURCES.sha256)
```

The libraries are built by running `docker-run.sh` with the ABI as its
argument (an optional second argument names another image tag). The script
hard-codes the container flags and runs exactly this command, shown
here for both ABIs:

```
docker run --rm --cap-drop=ALL --security-opt=no-new-privileges -e ABI=arm64-v8a   -v "$PWD/out:/build/out" zerion-monero-build:v0.18.5.5
docker run --rm --cap-drop=ALL --security-opt=no-new-privileges -e ABI=armeabi-v7a -v "$PWD/out:/build/out" zerion-monero-build:v0.18.5.5
```

The image runs the build as the unprivileged user `builder` (uid 1000), not as
root. When the container is started by `docker-run.sh` or by the command
above, every Linux capability is dropped and the process cannot gain new
privileges; the build needs neither. These two restrictions come from the
`docker run` flags, not from the image, so a container started another way
does not have them. The arm64-v8a library built with the two flags on
2026-11-23 was byte-identical to the pinned one. On a Linux host, make `out`
writable by uid 1000 (the script creates it); Docker Desktop maps the mount
for you.

Then copy each `libzmonero.so` into
`zerion-android/src/main/jniLibs/<abi>/` and run the 16 KB verification
(`packaging/monero-android/verify-16k.sh`) plus the equivalence/lifecycle tests.

## Integrity model

`libzmonero.so` ships inside the APK's `jniLibs` and is loaded with
`System.loadLibrary("zmonero")` from the app's own extracted native-library
directory. Its integrity therefore rests on the **APK signature** (the whole
package, this library included, is signed and cannot be modified without
re-signing) together with the reproducible build and the per-ABI SHA-256 hashes
published above, which anyone can recompute from the pinned source and image to
verify a shipped APK. There is no runtime self-hash of it: the earlier
`TorBinaryIntegrity` pin set was removed, and a runtime self-hash of a library loaded from the same
signed APK would add nothing over the signature (an attacker able to replace the
in-APK library could equally patch the check). Adding the Monero library to that
runtime set remains available as optional defense-in-depth but is not what
protects it today; the build-time reproducible-hash gate is the meaningful
control and is the one to extend to the Monero library (see the release
checklist).

The build has two gates on this library. `verifyMoneroNativeArtifacts` checks the
files in `zerion-android/src/main/jniLibs`. `verifyMoneroMergedNative<Variant>`
checks the library after the Android plugin merged every source folder, which is
the file that is packaged: a `libzmonero.so` placed in a flavor or build type
folder (`src/official/jniLibs`, `src/release/jniLibs`) replaces the one in
`src/main` during the merge, and the second gate stops the build when the merged
file does not have the pinned hash.

## Additional pinned dependencies (required by Monero)

Monero v0.18.5.5 hard-requires these; all are built from source, none prebuilt:

| Component | Pin |
|---|---|
| libiconv | 1.17 (Boost.Locale backend on Android) |
| expat | 2.11.0 (needed to configure unbound; no expat code is linked into the library) |
| unbound | 1.26.3 (linked; no call the app makes reaches the resolver, see "DNS resolver in the library") |
| ZeroMQ | 4.3.5 |

Notes recorded during bring-up:
- Boost.Locale is built with the iconv backend (`boost.locale.icu=off`,
  `iconv=on`, posix/std/winapi backends off) because Android bionic lacks
  `monetary.h`/`nl_langinfo_l` at API 24.
- expat, unbound, libiconv and ZeroMQ are compiled with `-fPIC` so they link
  into the shared `libzmonero.so`.
- RandomX is built in interpreter mode (no aarch64 JIT) via two minimal patches
  to the RandomX submodule: `external/randomx/src/common.hpp` selects the
  fallback (interpreter) compiler on aarch64 (`using JitCompiler =
  JitCompilerFallback`), and `external/randomx/CMakeLists.txt` drops the aarch64
  JIT sources. A daemon-trusting light wallet never executes RandomX
  proof-of-work; the Monero `wallet_api` links RandomX only for the
  `randomx_get_flags` CPU-feature query symbol, which must resolve at `dlopen`
  and which the interpreter build still provides (no `get_block_longhash` /
  RandomX hashing is ever called). This also drops the RandomX aarch64 JIT
  template, whose out-of-range conditional branch cannot be
  linked into a library this large. The build asserts both patches are present
  exactly once and fails otherwise, so the change cannot silently drift.
- epee's HTTP client (`contrib/epee/include/net/http_client.h`), which carries
  every wallet request to the node, collects a whole response body in memory
  and takes its size from the node. Four minimal patches bound it with a cap
  chosen per request: a `Content-Length` above the cap is refused before the
  body is read, and a body (sized, chunked or connection-close) that would grow
  past it ends the request with an error, which the wallet treats like any
  other failed request to the node. The cap is set when the wallet sends the
  request, from the request alone: 128 MiB for the binary endpoints (`*.bin`)
  and the transaction fetch (`/gettransactions`), 1 MiB for the JSON-RPC
  methods whose replies are a few hundred bytes of metadata (`get_version`,
  `get_info`, `get_fee_estimate`, `hard_fork_info`, the block header lookups,
  the RPC access methods), and 64 MiB for every other request (the JSON-RPC
  output distribution and histogram, the block header range, the transaction
  pool and the small JSON endpoints). The JSON-RPC method name is read from
  the request body the wallet built, never from the reply. The largest reply a
  correct daemon sends is a `get_blocks.bin` chunk, which the daemon stops
  filling at `FIND_BLOCKCHAIN_SUPPLEMENT_MAX_SIZE` (100 MiB) or 1000 blocks,
  plus the chunk's output indices; the daemon's `--rpc-response-soft-limit`
  (25 MiB by default) bounds its send queue, not a single reply. The large cap
  therefore sits above anything an honest node can send, the small cap above
  any honest metadata reply, and a hostile node can no longer make the app
  allocate without limit, nor make it hold tens of megabytes for a request
  that asks for a version string. A reply with a Content-Length is stopped by
  the header check alone (the body cannot exceed the declared length); the
  running check is what stops a chunked or connection-close body. The build
  asserts all four patches are present exactly once and fails otherwise.
  Two more patches bound the two buffers the client fills before any body is
  counted: the reply header, collected until its blank line, is refused once
  it passes 64 KiB without one, and the size line of a chunk is refused once
  it passes 1 KiB without its line end. Before them a node could send a header
  or a chunk size line that never ends and grow either buffer without limit.
  An honest daemon's reply header is a few hundred bytes and its chunk size
  lines a few bytes. A third patch empties the chunk buffer at the start of
  every chunked reply, so bytes a failed reply left in it cannot break the
  next reply on the same client. The build asserts each of the three is
  present exactly once.
- Only the JNI entry points are exported. The link uses the version script
  `jni/zmonero.map` (global: `JNI_OnLoad` and the
  `Java_com_professor_zerion_android_vault_wallet_xmr_NativeMonero_*`
  functions; local: everything else) together with `-Wl,--exclude-libs,ALL`,
  so every symbol of the statically linked archives (OpenSSL, Boost,
  libsodium, unbound, expat, the C++ runtime and Monero itself) stays local:
  no other library in the process can resolve or interpose those symbols, and
  the dynamic symbol table shrinks from about 29 800 entries to the 54 JNI
  entry points. The build reads the exports back with `llvm-nm -D
  --defined-only` and fails on anything outside that set; `verify-exports.sh`
  runs the same check on the shipped libraries, and the map's SHA-256 is
  recorded in `buildinfo.txt`. Builds before 2026-11-20 exported the archives'
  symbols as well (see the superseded hashes below).
- The C++ runtime is linked statically (`-static-libstdc++`) so `libzmonero.so`
  is self-contained: its only dynamic dependencies are Android-system libraries
  (`liblog.so`, `libm.so`, `libdl.so`, `libc.so`) - no `libc++_shared.so`.
- The host `generate_translations_header` tool is built with the host gcc (the
  NDK cross compilers are unset before the Monero configure) so the cross build
  never runs a target binary.

## Build environment (3.0.15)

F-Droid's build of 3.0.14 (versionCode 31400) built `libzmonero.so` for
arm64-v8a with SHA-256 `7b74e8ec8ea1e58b0c223817b7b41b08fb368991550a830b3df7da35659d67c9`
and the gate refused it. The same recipe in F-Droid's `buildserver-trixie`
image reproduces the accepted hashes below with eight to twenty CPUs, as the
`vagrant` user with the NDK under `/opt/android-sdk/ndk/27.1.12297006`, and on a
file system that reverses directory order, so the difference comes from the
environment the build is started in. The 3.0.14 script passed that
environment to every compiler: with compiler and linker flags, a different
umask and a git configuration that rewrites line endings set by the caller, it
did not even build.

Since 3.0.15 `build-monero-android.sh` re-executes itself with `env -i`, passing
only the pinned versions, the NDK path and the ABI, with `LC_ALL=C`, `TZ=UTC`,
`umask 022`, an empty `HOME` and git reading no system or user configuration.
Under the same hostile environment it builds the accepted arm64-v8a hash, and
`fdroid-build.sh` run as in the F-Droid recipe builds both accepted hashes; the
accepted hashes do not change. Each build also writes
`out/<abi>/buildinfo.txt` (tool versions, host facts, the optional Monero
features CMake settled on and the SHA-256 of every archive in the link), and
the Gradle gate prints that file when it refuses a library, so a host that
builds different bytes can be compared with the reference stage by stage.

## DNS resolver in the library

Monero's common code holds one DNS resolver (`tools::DNSResolver`, built on
libunbound and created on first use). In the pinned source, v0.18.5.5, it is
reached from four places only:

- `WalletManager::resolveOpenAlias` and
  `get_account_address_from_str_or_url` (OpenAlias: a TXT lookup for a name
  given in place of an address);
- `WalletManager::checkUpdates` (TXT lookups of `updates.moneropulse.*`);
- `checkpoints::load_checkpoints_from_dns` (TXT lookups of
  `checkpoints.moneropulse.*`), which only the daemon's blockchain code
  calls;
- `net::dnssec::resolve_hostname`, which nothing in the pinned source calls.

The object files of the built archives agree with this list: only the
files that hold these functions, and the daemon's `blockchain.cpp` and
`cryptonote_core.cpp`, refer to the resolver. One more function touches
libunbound without asking it anything: the startup check behind
`Utils::onStartup` creates and deletes an unbound context to see whether it
was built with threads. The shim does not call it.

The shim calls none of them and nothing that leads to them. It has no entry
point for OpenAlias or for the update check. It validates addresses with
`Wallet::addressValid` and `get_account_address_from_str`, which parse the
text and look nothing up. The wallet calls it does make (create, restore,
open, `init`, refresh, `createTransaction`, commit, history, background sync
and the transaction lookup over `invoke_http_json`) contain no resolver
call: `wallet2` keeps a `m_use_dns` flag that no code reads, the segregation
height is a constant, the wallet loads only the built-in checkpoints, and
the local-address check in `init` parses an IP literal without a lookup.
The host names and the `/etc/resolv.conf` string are in the library because
the object files that hold the four functions are linked as a whole. The
app's use of the library therefore sends no DNS query through unbound. How
the daemon's own host name is handled is a separate matter, described under
the build flags: it goes to the SOCKS proxy unresolved, or to the device's
resolver in Direct mode.

There is no switch for the resolver. Monero's CMake requires libunbound and
has no option to build without it; `wallet2::enable_dns(false)` only sets
the flag that nothing reads; the `DNS_PUBLIC` environment variable only
chooses which resolvers are asked, over TCP. If the resolver were ever
reached on Android, where `/etc/resolv.conf` does not exist, libunbound
would resolve by itself from the root servers, from the device and outside
Tor, and Monero would then fall back to five public resolvers compiled into
it. Making that impossible, and not only unreachable, needs either one more
patch in the build script (a resolver that returns no records) or a
`DNS_PUBLIC` value set by the shim before the first use. Neither is done:
nothing reaches the resolver today, and both would change the library.

## Accepted hashes (Monero v0.18.5.5, unbound 1.26.3 and expat 2.11.0, 2026-12-23)

These are the values for the Gradle gate since the Monero pin moved from
v0.18.5.4 (`85f036ba`) to v0.18.5.5 (`618450bc`), the newest release of the
0.18 line (tagged 3 December 2026), and unbound and expat moved to their
current releases.

How the Monero pin was checked. The tag object
`92b033f6233141c2e58040183a9a44b9767758d0` points at the pinned commit and
its signature verifies with luigi1111's key
`8777AB8F778EE89487A2F8E7F4ACA0183641E010`, read from
`utils/gpg_keys/luigi1111.asc` of the previously pinned commit, so the trust
anchor is the tree this recipe already built from. As a second check,
getmonero.org's `hashes.txt` (signed 7 December 2026 by binaryFate, key
`81AC591FE9C4B65C5806AFC3F0AF4D462A0BDF92`, from the same directory of the
previously pinned commit) names v0.18.5.5, and the source tarball it lists
(`monero-source-v0.18.5.5.tar.bz2`, SHA-256
`8f50ff05ec98187168c21d938beedf284a75e5bf12edd33b12e71e4eb4195fc4`) holds
1371 files outside the four submodules, each byte for byte the file of the
git tree at the pinned commit; the git tree has twelve more, all git and CI
metadata.

What changed in Monero for the wallet. v0.18.5.5 rejects truncated varints,
handles the smallest 64-bit value in the portable archive format, accepts an
offline-signed transaction set without key images when the wallet already
knows them (a path the app does not use), adds one built-in checkpoint
(height 3819000), and fixes a data race and header scanning in the
connection code that serves requests, which is not the HTTP client the
wallet uses; the rest concerns the daemon and its peer-to-peer code. The
supercop submodule moved (`633500ad` to `7934c2ee`); it is compiled for
amd64 only, and these builds use Monero's internal wallet crypto, as the
build log states. The RandomX submodule is unchanged (`12f2c2ff`). None of
the files the recipe patches changed between the two tags
(`contrib/epee/include/net/http_client.h`, `src/wallet/api/wallet.cpp`,
`wallet.h`, `pending_transaction.h`, RandomX), so every documented patch
applies as before, exactly once, which the build asserts. The shim and the
export map are unchanged and compile unchanged against the new headers.

Dependencies. unbound moves from 1.22.0 to 1.26.3 and expat from 2.8.5 to
2.11.0; the pins table says how each tarball was checked. NLnet Labs
fixed several rounds of security issues in unbound in between, the latest
in 1.26.3 on 9 December 2026, with memory errors in DNSSEC validation and
in reply handling among them (for example CVE-2026-33278, CVE-2026-81642
and CVE-2026-82717). No call of the app reaches the resolver (see "DNS
resolver in the library"), but its code is in the library, so it follows
the current release. expat 2.9.0, 2.10.0 and 2.11.0 each fix security
issues in the parser; expat is only a build dependency of unbound here. The
other pins were reviewed and stay:

- OpenSSL 3.5.9. OpenSSL 3.5.10 (1 December 2026) fixes thirteen issues, the
  most severe rated Low by the project. None is in code this library runs:
  the TLS 1.3 key share issue needs a server with the Suite B flag, the
  others are in QUIC, DANE, CMS and PKCS#7 with CRL checking, AES-SIV and
  AES-GCM-SIV, and a PEM reader that is affected only when an application
  hands it a list of its own. The pinned Monero source was searched for
  these interfaces and calls none of them: no CMS or PKCS#7, no DANE call
  (its TLSA lookup returns text from unbound, is never given to OpenSSL and
  has no caller), no CRL checking, no Suite B flag. The pin therefore stays
  at the patch release the Tor build uses (`docs/SUPPLY_CHAIN.md`); the two
  move together. For that move: the 3.5.10 tarball has SHA-256
  `809c73022dfbda5dc7c6c6908cb838d59cbbace61c02f4e6b5cbf0b3c456ca03`, equal
  to the published `.sha256`, and its signature verifies with the subkey
  named in the pins table.
- libsodium 1.0.19. With the hardware wallet code off, the library uses
  libsodium for a constant-time comparison and SipHash only. The one
  security fix since (point validation in
  `crypto_core_ed25519_is_valid_point`, released with 1.0.21) is in a
  function Monero does not call.
- Boost 1.84.0. The Boost project publishes no security releases or
  advisories of its own, and the release notes of 1.85 to 1.93 were not
  read line by line for this update. A move to a new Boost is a larger
  change than this one; Monero's own build of this tag pins 1.69.0.
- libiconv 1.17. Releases 1.18, 1.19 and 1.19.1 list no security fix.
- ZeroMQ 4.3.5, still the newest release. Monero's configure step needs it;
  it is not on the link line of the library.

Every dependency archive other than `libunbound.a` and `libexpat.a` (`dep`
lines of `buildinfo.txt`) hashes exactly as in the `buildinfo.txt` kept from
the build of 2026-11-20, whose dependency archives the later sections record
as unchanged, and the tool lines are the same. The library embeds
`0.18.5.5-release`, `OpenSSL 3.5.9 29 Sep 2026`, the unbound version
`1.26.3`, the cap messages of the documented patches and no expat code. The
dynamic symbol table holds the
same 54 `Java_` and `JNI_` entry points as before, name for name. The ELF
facts are unchanged: four LOAD segments aligned to 16 KB on arm64-v8a (4 KB
on armeabi-v7a), `BIND_NOW`, no symbol table and no debug sections, and
only `liblog.so`, `libm.so`, `libdl.so` and `libc.so` as `NEEDED`. Sizes:
16995056 bytes (arm64-v8a) and 12379368 bytes (armeabi-v7a).

Produced in two independent environments that agree byte for byte: the
pinned image of this directory's Dockerfile (`docker build -t
zerion-monero-build:v0.18.5.5 .`, then `docker-run.sh` per ABI, one fresh
container each, as the `builder` user with every capability dropped) and
F-Droid's `registry.gitlab.com/fdroid/fdroidserver:buildserver-trixie` image
(digest `sha256:9cb68105642ca4e7b295f0ceab10f069f5b3247dc18fa7c36046e9d81aa469a8`),
prepared as the recipe's `sudo` step prepares it, where `fdroid-build.sh`
ran as `vagrant` with NDK r27b, its zip hash checked, under
`/opt/android-sdk/ndk/27.1.12297006`. The two differ in their host tools
(CMake 3.25.1 against 3.31.6, and the make, Perl, git and Python versions).
Every dependency archive is identical in both, the Monero archives, which
are compiled with `-g`, differ, and the stripped libraries are identical;
`out/<abi>/buildinfo.txt` records both.

- **libzmonero.so arm64-v8a SHA-256:
  `f7f347b63241d7defb864413c1d070314cf6a89f76f28f5cd51fc891f0bba660`**
- **libzmonero.so armeabi-v7a SHA-256:
  `58445bd32f4f2515f7580e2831f933321f2f1e9cf1e8888893d2288917d03310`**

They supersede `54651364…` / `e52735b3…` (Monero v0.18.5.4, unbound 1.22.0
and expat 2.8.5), listed below for the record.

## Previous hashes (reply header and chunk size line caps, 2026-11-25)

These were the values the Gradle gate enforced since the two patches that bound
the reply header and the chunk size line, and the patch that empties the chunk
buffer for every chunked reply (build flags above), were added.
Nothing else in the recipe changed: the Monero commit, the four body cap
patches, the export map, the shim, the dependency pins, the NDK, the base image
and the snapshot package versions are the same, and every dependency archive
(`dep` lines of `buildinfo.txt`) hashes exactly as in the previous build. The
library embeds `0.18.5.4-release`, the body cap message and the new header cap
message.

Produced in two independent environments that agree byte for byte: the
pinned image of this directory's Dockerfile (`docker build -t
zerion-monero-build:v0.18.5.4-hdr2 .`, then `docker-run.sh` per ABI with that
tag, as the `builder` user with every capability dropped) and F-Droid's
`registry.gitlab.com/fdroid/fdroidserver:buildserver-trixie` image, prepared
as the recipe's `sudo` step prepares it, where `fdroid-build.sh` ran as
`vagrant` with NDK r27b under `/opt/android-sdk/ndk/27.1.12297006`.

- **libzmonero.so arm64-v8a SHA-256:
  `54651364705d257f24c74d496bc3f69d8d3c17fcb51ae25cf7f1fe09e75d3e6b`**
- **libzmonero.so armeabi-v7a SHA-256:
  `e52735b34fd3c55c0e4306cdb303ab0f4b1d2418c7046ea67cec2e2e6fdedc6b`**

They supersede `e0336d5d…` / `6d870954…` (no header or chunk size line cap),
listed below for the record.

## Previous hashes (JNI-only exports, 2026-11-20)

These are the values the Gradle gate enforced since the link step gained the
version script `jni/zmonero.map` and `-Wl,--exclude-libs,ALL` (build flags
above). Nothing else in the recipe changed: the Monero commit, the four epee
patches, the shim, the dependency pins, the NDK, the base image and the
snapshot package versions are the same, and every dependency archive (`dep`
lines of `buildinfo.txt`) hashes exactly as in the previous build. The
dynamic symbol table now holds exactly the 54 `Java_` and `JNI_` entry points
of the previous builds and nothing else; the library embeds
`0.18.5.4-release`, the two cap messages and `OpenSSL 3.5.9 29 Sep 2026`. The
ELF facts are unchanged: four LOAD segments aligned to 16 KB on arm64-v8a
(4 KB on armeabi-v7a), `BIND_NOW`, and only `liblog.so`, `libm.so`,
`libdl.so` and `libc.so` as `NEEDED`.

Produced in two independent environments that agree byte for byte: the
pinned image of this directory's Dockerfile (`docker build -t
zerion-monero-build:v0.18.5.4-exports .`, one fresh container per ABI, each
from an empty `/build`, as the `builder` user) and F-Droid's
`registry.gitlab.com/fdroid/fdroidserver:buildserver-trixie` image, prepared
as the recipe's `sudo` step prepares it, where `fdroid-build.sh` ran as
`vagrant` with NDK r27b under `/opt/android-sdk/ndk/27.1.12297006`.

- **libzmonero.so arm64-v8a SHA-256:
  `e0336d5dbc98def490c1d2a689adf86b372bc36470c22e0eeea40729f11192e1`**
- **libzmonero.so armeabi-v7a SHA-256:
  `6d870954fe3ed3fa090686250b96948f3bd305ad328b0cd5f8d5462255c411f9`**

They supersede `92c826d0…` / `e2c49fcd…` (per-request caps, archive symbols
still exported), listed below for the record.

## Previous hashes (per-request HTTP body caps, 2026-11-19)

These are the values the Gradle gate enforced since the epee patch set grew
from two pieces to four (build flags above): the response body cap is now
chosen per request when the wallet sends it, 128 MiB for the binary endpoints
and the transaction fetch, 1 MiB for the small JSON-RPC metadata methods and
64 MiB for everything else, in place of one 128 MiB cap for every request.
Nothing else in the recipe changed: the Monero commit, the shim, the
dependency pins, the NDK, the base image and the snapshot package versions
are the same, and every dependency archive (`dep` lines of `buildinfo.txt`)
hashes exactly as in the previous build, so the new bytes come from the
patched header alone. The library embeds `0.18.5.4-release` and the two new
cap messages, and no `0.18.5.1`; the 54 exported `Java_` and `JNI_` symbols
are identical to the previous build. The ELF facts are unchanged: four LOAD
segments aligned to 16 KB on arm64-v8a (4 KB on armeabi-v7a), `BIND_NOW`,
and only `liblog.so`, `libm.so`, `libdl.so` and `libc.so` as `NEEDED`.

Produced in two independent environments that agree byte for byte: the
pinned image of this directory's Dockerfile (`docker build -t
zerion-monero-build:v0.18.5.4-caps .`, one fresh container per ABI, each
from an empty `/build`, as the `builder` user) and F-Droid's
`registry.gitlab.com/fdroid/fdroidserver:buildserver-trixie` image, prepared
as the recipe's `sudo` step prepares it, where `fdroid-build.sh` ran as
`vagrant` with NDK r27b under `/opt/android-sdk/ndk/27.1.12297006` the way
the recipe's `build` step runs it.

- **libzmonero.so arm64-v8a SHA-256:
  `92c826d09da094e937213b765aff9070b89da87a342b397831770d96c265a201`**
- **libzmonero.so armeabi-v7a SHA-256:
  `e2c49fcd9f62b7c5c679352c9607dfa0b324314b3ded39101ba3256c292c1fbc`**

They supersede `672277dc…` / `3d6039a5…` (one 128 MiB cap), listed below for
the record.

## Previous hashes (Monero v0.18.5.4 and the HTTP body cap, 2026-11-04)

These are the values the Gradle gate enforced since the Monero pin moved
from v0.18.5.1 (`4f92268d`) to v0.18.5.4 (`85f036ba`), the newest release
of the 0.18 line (17 October 2026), and since the fourth documented patch
bounded epee's HTTP response body at 128 MiB (build flags above). v0.18.5.3
fixed lifetime and data race bugs in the wallet's refresh path (upstream
#11151, #11135, #11173) and hardened the wallet against misbehaving nodes;
v0.18.5.4 added DNSSEC and RPC fixes. The RandomX submodule moved with the
tag (`6c4340ba` to `12f2c2ff`); all four documented patches apply exactly
once, which the build asserts. Nothing else in the recipe changed: the
shim, the dependency pins, the NDK, the base image and the snapshot package
versions are the same, and every dependency archive (`dep` lines of
`buildinfo.txt`) hashes exactly as in the previous build, so the new bytes
come from Monero alone. The library embeds `0.18.5.4-release` and no
`0.18.5.1`, and `OpenSSL 3.5.9 29 Sep 2026`; the 54 exported `Java_` and
`JNI_` symbols (`llvm-nm -D --defined-only`) are identical to the previous
build. The ELF facts are unchanged: four LOAD
segments aligned to 16 KB on arm64-v8a (4 KB on armeabi-v7a), and only
`liblog.so`, `libm.so`, `libdl.so` and `libc.so` as `NEEDED`.

Produced in two independent environments that agree byte for byte: the
pinned image of this directory's Dockerfile (`docker build -t
zerion-monero-build:v0.18.5.4 .`, one fresh container per ABI, each from an
empty `/build`, as the `builder` user) and F-Droid's
`registry.gitlab.com/fdroid/fdroidserver:buildserver-trixie` image, where
`fdroid-build.sh` ran as `vagrant` with NDK r27b under
`/opt/android-sdk/ndk/27.1.12297006` the way the recipe's `build` step runs
it. A first round with the body cap at 64 MiB had produced `03f5aabd…` /
`4e8cde70…`, also identical in both environments; the cap was raised to
128 MiB before anything shipped (see the build flags) and both environments
rebuilt.

- **libzmonero.so arm64-v8a SHA-256:
  `672277dc1371cc3e8e267f6e83cbb26523ac27ceef804b7a4b1d6e0633e8e30a`**
- **libzmonero.so armeabi-v7a SHA-256:
  `3d6039a50ae40d42e91350f8ddfc11502d31e24bbbe6258d0f1a17638251a784`**

They supersede `615d8015…` / `f87c8c11…` (OpenSSL 3.5.9, Monero v0.18.5.1),
listed below for the record.

## Previous hashes (OpenSSL 3.5.9, 2026-10-19)

These are the values the Gradle gate enforced since the OpenSSL pin moved
from 3.5.8 to 3.5.9. The daemon connection of the pinned wallet API attempts
a TLS handshake (SSL autodetect, see the build flags above), so a remote
node's certificate reaches the bundled OpenSSL and CVE-2026-35189 was within
reach of a malicious node; `docs/SUPPLY_CHAIN.md` also requires the Tor and
Monero copies of OpenSSL to be at the same patch release. The tarball hash
in `build-monero-android.sh` was taken from openssl.org, compared with the
GitHub release asset and its published `.sha256`, and the `.asc` signature
was verified against the OpenSSL signing certificate (pins table). Nothing
else in the recipe changed: the shim, the three documented patches, the
other dependency pins, the Monero commit, the NDK, the base image and the
snapshot package versions are the same. The library embeds the string
`OpenSSL 3.5.9 29 Sep 2026` and no `3.5.8`; the 54 JNI exports are identical
to the previous build, and the export delta (32 added, 10 removed) is confined
to OpenSSL's own internal symbols. The ELF facts are unchanged: four
LOAD segments aligned to 16 KB on arm64-v8a (4 KB on armeabi-v7a), RELRO
with `BIND_NOW`, no symbol table and no debug sections, and only
`liblog.so`, `libm.so`, `libdl.so` and `libc.so` as `NEEDED`.

Produced in two independent environments that agree byte for byte: the
pinned image of this directory's Dockerfile (`docker build -t
zerion-monero-build:w11-ossl359 .`, one fresh container per ABI, each from
an empty `/build`) and F-Droid's
`registry.gitlab.com/fdroid/fdroidserver:buildserver-trixie` image, where
`fdroid-build.sh` ran as `vagrant` with the NDK under `/opt/ndk` the way the
recipe's `prebuild` runs it. Each environment built each ABI twice, in two
rounds on the same day, with the same result. The two environments differ
in their host tools (CMake 3.25.1 against 3.31.6, Perl, Python and git
versions, and ccache found only in the pinned image), and the Monero
archives they compile hash differently (Monero is compiled with `-g`; the
link step strips the library), while every dependency archive and the
stripped library are identical; `out/<abi>/buildinfo.txt` records both.

- **libzmonero.so arm64-v8a SHA-256:
  `615d80158238acdd67a896641190a55615f558701a36763f88e1bb84e9620793`**
- **libzmonero.so armeabi-v7a SHA-256:
  `f87c8c11ea653df6e371d981f009a664d2243e691b72080fe79154f4e08555f9`**

They supersede `36fef47d…` / `f382b119…` (OpenSSL 3.5.8, friend accessors
and pinned build image), listed below for the record.

## Previous hashes (friend accessors and pinned build image, 2026-09-22)

These were the values the Gradle gate enforced since two changes to the
recipe. The shim no longer redefines the access specifier around the wallet
API headers: the build script's third documented patch makes `WalletImpl`
and `PendingTransactionImpl` declare the shim's `ZerionWalletAccess` struct
a friend, and the shim reaches the refresh mutex, the constructed
transactions, `stopRefresh` and the underlying `wallet2` through that struct,
so every translation unit compiles one class definition. The build
image is pinned by the base image's content digest and installs its host
toolchain from a dated Debian snapshot at exact package versions (SC-10);
the package versions are the ones the previous hashes were produced with.
The recipe also pins the build clock: OpenSSL writes its build date into
libcrypto unless `SOURCE_DATE_EPOCH` is set, and two builds of the previous
recipe differed by exactly that string (which shifts the read-only data
after it), so `build-monero-android.sh` exports one fixed value on every
host, including the F-Droid build server, which otherwise sets a per-commit
value of its own. Nothing else changed: the dependency pins, the Monero
commit, the NDK and the other two patches are the same. Produced by
`docker build -t zerion-monero-build:r5 .` from this directory and one fresh
container per ABI, each from an empty `/build`; a second arm64-v8a build from
another fresh container produced the same bytes.

- **libzmonero.so arm64-v8a SHA-256:
  `36fef47d05ec6274f9db7d60c4f3187636dea73cc0c741deea66423f820a66c5`**
- **libzmonero.so armeabi-v7a SHA-256:
  `f382b1190f4a9744157ce2041d89cc78fb7c3b459211b3e8abf713d301a4a66c`**

They supersede `7358be68…` / `c4e19ca0…` (OpenSSL 3.5.8 build), listed
below for the record.

## Previous hashes (clean rebuild on OpenSSL 3.5.8 and expat 2.8.5, 2026-09-22)

These were the values the Gradle gate enforced since the dependency pins moved
from OpenSSL 1.1.1w (end of life) to OpenSSL 3.5.8 LTS and from expat 2.6.4 to
expat 2.8.5 (SC-04). Nothing else in the recipe changed: the shim, the build
script's two documented patches, unbound 1.22.0, the Monero commit and the
NDK are the same as for the previous hashes. Produced by
`docker build -t zerion-monero-build:r4 .` from this directory and one fresh
container per ABI, each from an empty `/build`. The arm64 library embeds the
string `OpenSSL 3.5.8` and no `1.1.1w`.

- **libzmonero.so arm64-v8a SHA-256:
  `7358be68861ce806770422dcd2b3e68396e60a84e4461ee2b0eae1a64f2c7a5d`**
- **libzmonero.so armeabi-v7a SHA-256:
  `c4e19ca0cb36699ff9c0a0ec550119400488a9dd68eb7c08d6754d2212dc4a32`**

They supersede `62471e48…` / `07296eae…` (gated shim build), listed below
for the record.

## Previous hashes (clean rebuild with the gated shim, 2026-09-22)

These were the values the Gradle gate enforced after the JNI shim gained
wallet-level synchronisation and the remaining shim findings of the 3.0.11
assessment were fixed (the trusted-daemon flag, the persisting close,
wallet-level synchronisation, early log silencing and the asynchronous
rescan). Only `jni/zmonero.cpp` changed; the build script,
its two documented patches, the dependency set and the Monero commit are
unchanged. Produced by `docker build -t zerion-monero-build:r3 .` from this
directory and one fresh container per ABI, each from an empty `/build`.

What the shim now does:

- Wallet-level synchronisation. Everything the Java side polls
  (balances, scanned height, subaddress count, transaction history) is
  mutated by the wallet API's refresh thread with no lock a caller could
  take. The API serialises its own refresh passes on
  `WalletImpl::m_refreshMutex2`; the shim uses that mutex as the wallet
  gate. A read that can take it reads live state with no refresh in flight
  and refreshes the shim's snapshot; a read that cannot is served from the
  snapshot the refresh thread itself keeps through a `WalletListener`
  installed at open, whose callbacks run on the refresh thread between
  blocks, where the state is consistent (figures every 100 blocks or once a
  second, plus on every money event, and figures and history at the end of
  each pass). `init`, `store`, subaddress creation, the refresh-from height
  and transaction creation take the gate or fail closed (the Java side
  quiesces the refresh thread before each of them, so in practice the gate
  is free); relay takes it unconditionally. The wallet's own
  `TransactionHistory` is therefore rebuilt only under the gate, on either
  thread, which also excludes the history race structurally; the build
  script's history patch stays as a second line.
- Logging is silenced in `JNI_OnLoad`, before any address validator can run;
  the validators silence again explicitly. `wallet2::get_seed`
  prints to stdout only for a non-deterministic wallet, which Zerion never
  creates, and never prints the seed.
- A persisting close stores under the gate, always frees the wallet
  (closing without a store and deleting it directly if the API's close
  fails), and reports whether the cache was written.
- The trusted-daemon flag is applied after `init`, which otherwise
  overrides it from loopback detection, and can be read back.
- `nRescanBlockchain` hands the rescan to the refresh thread instead of
  running it on the caller.

- **libzmonero.so arm64-v8a SHA-256:
  `62471e48ce317f26f6acfc1e55cfcc764f7e121b0202dce7a6aaff1e87085b86`**
- **libzmonero.so armeabi-v7a SHA-256:
  `07296eaee22a6541ea2787c3f6adc01fd2ec0d4685971c92bea93f21752abe36`**

They supersede `d02388a8…` / `79e72e60…` (history patch build), listed
below for the record.

## Previous hashes (clean rebuild with the history patch, 2026-09-21)

These were the values the Gradle gate enforced after the transaction
history race fix. `build-monero-android.sh` gained a second documented
patch: the wallet API refresh thread no longer refreshes the transaction
history when it finds it empty (`WalletImpl::doRefresh` in
`src/wallet/api/wallet.cpp`), because the JNI shim refreshes and reads the
history itself and the two rebuilt the same objects concurrently, which let
the shim dereference objects the refresh thread had just deleted. The build
verifies that the patch is present exactly once. Produced by
`docker build -t zerion-monero-build:r2 .` from this directory and one fresh
container per ABI, each from an empty `/build`; a second fresh arm64 build
reproduced the same bytes.

- **libzmonero.so arm64-v8a SHA-256:
  `d02388a85912a57126af3ab6a76aa1698e55d4674d53dd678de34b55777e6c75`**
- **libzmonero.so armeabi-v7a SHA-256:
  `79e72e60551730c6a95757d9a81b51388b43a99efaff84624e3df7698f9dbc99`**

They supersede `6c59b64b…` / `4e6df174…` (3.0.11), listed below for the
record.

## Previous hashes (clean rebuild from the committed recipe, 2026-09-21, 3.0.11)

These are the values the Gradle gate enforces. They were produced by running
`build-monero-android.sh` exactly as committed, from an empty `/build`, in two
independent environments that agree byte for byte: the pinned
`debian:bookworm-20250630-slim` image of this directory's Dockerfile and
F-Droid's `registry.gitlab.com/fdroid/fdroidserver:buildserver-trixie`. Each
was run twice in the trixie image with identical results.

- **libzmonero.so arm64-v8a SHA-256:
  `6c59b64b5ae06c1189fdf27c4e5551c6c3f8bad83016c9b6311d0fff5ed0f2a3`**
- **libzmonero.so armeabi-v7a SHA-256:
  `4e6df1748fbb1aeb4ac6baac7562218cec0d339ac6e9227229b27916d660920b`**

They supersede `6b5458bd…` / `c45bf4c9…` (the libraries shipped in 3.0.10).
Those were relinked with `relink.sh` against dependency archives cached from
a build of an earlier revision of this script; the committed recipe cannot
reproduce them from a clean tree, which is why F-Droid could not verify
3.0.10. Only the dependency inputs differ: a fresh build's `libboost_thread.a`
pulls one more `boost::exception` object into the link. The script now refuses
a cache that was not produced by the current revision (`.recipe.sha256`
stamps under `/build/deps/<abi>` and `/build/monero`), and `relink.sh` refuses
to relink over such a cache.

The link step consumes the Monero archives in a fixed, explicit order. Until
3.0.11 the script enumerated them with an unsorted `find`, whose order is a
property of the host filesystem, and lld lays the output out in input order:
F-Droid's runner and a local build produced byte-identical dependency and
Monero archives (every input hashed the same on both sides) yet different
`libzmonero.so` bytes, and relinking the same archives in sorted or reversed
order gave two further hashes. The pinned list is the order that produced the
accepted hashes above, so they remain valid; the script fails if the set of
archives ever differs from the list. For 3.0.11 itself the F-Droid recipe
applies the same order to the tagged script in a `prebuild` step.

## Recorded hashes (first observed, arm64-v8a build 2026-08-27; superseded)

- OpenSSL 1.1.1w tarball SHA-256: `cf3098950cb4d853ad95c0841f1f9c6d3dc102dccfcacd521d93925208b76ac8`
- libsodium 1.0.19 tarball SHA-256: `018d79fe0a045cca07331d37bd0cb57b2e838c51bc48fd837a1472e50068bbea`
  The libsodium project moved this release from `releases/` to `releases/old/` on its download site in December 2026. The build script asks the first address and then the second; the file and its hash are the same.
- libiconv 1.17 tarball SHA-256: `8f74213b56238c85a50a5329f77e06198771e70dd9a739779f4c02f65d971313`
- Boost 1.84.0 tarball SHA-256: `cc4b893acf645c9d4b698e9a0f08ca8846aa5d6c68275c14c3e7949c24109454`
- expat 2.6.4 tarball SHA-256: `8dc480b796163d4436e6f1352e71800a774f73dbae213f1860b60607d2a83ada`
- unbound 1.22.0 tarball SHA-256: `c5dd1bdef5d5685b2cedb749158dd152c52d44f65529a34ac15cd88d4b1b3d43`
- ZeroMQ 4.3.5 tarball SHA-256: `6653ef5910f17954861fe72332e68b03ca6e4d9c7160eb3a8de5a5a913bfab43`
- **libzmonero.so arm64-v8a SHA-256:
  `6b5458bd33cc21b0ad7d2b329bc4b265b37b9c2852b90bfb1b2da0e290dea037`**
  (RandomX interpreter-only build; all LOAD segments 16 KB-aligned; NEEDED =
  liblog/libm/libdl/libc only). This is the accepted arm64 artifact. Supersedes
  `3943db3d5c5b7088091f24e34191e43844bda32d097af6e83b3e42855e1ed074` (the JNI
  sentinel normalization below; deps/Monero `.a` inputs unchanged).
- libzmonero.so armeabi-v7a SHA-256:
  `c45bf4c949ba43fa43272f3b202531b74d5af45ad86fd3568109e1226ef8f151`
  (ELF32/ARM; 4 KB pages as expected for 32-bit ARM). Supersedes
  `e63d48b87dd92deb4a922cbefac12014eac58b65434d515f20478e0d4e55ad83`.
  **Status: BUILT + STATICALLY VERIFIED /
  RUNTIME UNVERIFIED** (no compatible 32-bit ARM runtime target available;
  runtime not inferred from arm64). 32-bit ARM RandomX has no JIT, so the
  interpreter patch is a no-op there.

Wrapper history (pinned Monero and dependency versions unchanged throughout):
- The background synchronization change (2026-08-28) added three forwarders for background, non-blocking
  synchronization: `nStartRefresh`, `nPauseRefresh`, `nSetAutoRefreshInterval`
  (wallet2_api `startRefresh` / `pauseRefresh` / `setAutoRefreshInterval`).
- The refresh thread change (2026-08-28) added `nStopRefreshThread`, which stops and joins the
  wallet's refresh thread (`WalletImpl::stopRefresh`). It is required before a
  persisting close because wallet2_api `close(store=true)` writes the cache
  before it stops the thread; without the join a lock during catch-up could
  persist a cache the scan was still mutating. `stopRefresh` is private in the
  pinned wallet2_api (reachable upstream only from the destructor, which runs
  after the store), so the wrapper includes `wallet.h` with private access
  enabled for that one call. The link step gained the include directories
  needed for `wallet.h` (`external`, `external/rapidjson/include`,
  `external/supercop/include`, the per-ABI `generated_include`).
- The Send review change (2026-08-28) added six read-only / synchronization
  forwarders for the Send review and reconciliation primitives, with no new
  relay path (`nCommit` is byte-for-byte unchanged: `commit("", false)`, one
  attempt, no retry, no re-sign, no failover):
  - `nTxIds` (all txids of a PendingTransaction as `String[]`, wallet2 order),
    `nTxCount`, `nTxDust` (inspection of the existing object only);
  - `nAddressKind` (mainnet classification via `get_account_address_from_str`),
    `nIntegratedAddress` (via `WalletImpl::integratedAddress`);
  - `nWaitRefreshIdle` (bounded `try_lock` on `m_refreshMutex2`, released
    immediately; never held across a sleep; the mutex is a plain
    `boost::mutex` in the pinned source, so a bounded poll is used, not a timed
    lock);
  - `nLookupTxs` (per-txid `/get_transactions` over the wallet's existing
    `invoke_http_json` connection: same proxy/Tor path, no failover, no retry;
    returns factual per-index codes only: pool / mined-height / missed /
    error).
  These reach `WalletImpl`'s private `m_refreshMutex2` and `m_wallet` through
  the `ZerionWalletAccess` friend struct the recipe declares in `wallet.h` and
  `pending_transaction.h` (r5; earlier builds redefined the access specifier
  around the header). Superseded SHAs: `66441ba1…` / `a4d3beb6…`.
- JNI sentinel normalization (2026-09-01) rebuilt both ABIs (arm64
  `6b5458bd33cc21b0ad7d2b329bc4b265b37b9c2852b90bfb1b2da0e290dea037`, armv7
  `c45bf4c949ba43fa43272f3b202531b74d5af45ad86fd3568109e1226ef8f151`). The sole
  source change is that `nTxCount` and `nTxDust` now return the canonical
  `NLONG_ERR` (`INT64_MIN`) on an invalid/wrong-kind/exception path, matching
  every other `jlong` accessor (they previously returned `-1`). No Monero/deps
  `.a` input changed; only the link-step `zmonero.cpp` differs, verified by
  relinking the prior source and reproducing the superseded hashes exactly
  (`3943db3d…` / `e63d48b8…`) before relinking the new source. Behavior is
  unchanged: the send-snapshot validator already rejected any `< 1` count and
  `< 0` dust, covering both sentinels.
- A hardening pass on the Send review change (2026-08-28) made three changes
  and rebuilt both ABIs (arm64
  `3943db3d5c5b7088091f24e34191e43844bda32d097af6e83b3e42855e1ed074`, armv7
  `e63d48b87dd92deb4a922cbefac12014eac58b65434d515f20478e0d4e55ad83`):
  - **removed `nIntegratedAddress`** from the production surface. The Send review only needs
    to classify an existing integrated address (`nAddressKind`, which reads the
    embedded payment id through Monero's parser), never to generate one from an
    arbitrary payment id, so the generator is gone rather than shipped unused.
    Integrated-classification tests now use fixed mainnet vectors from Monero's
    own `validate_address.py` suite.
  - **hardened `nLookupTxs` against adversarial daemon responses**: the request
    timeout is clamped to `[1s, 30s]` (down from 60 s) so a silent peer cannot
    wedge the caller's executor for a minute; a structurally invalid response
    (an unexpected or non-hex txid) fails the whole batch to error; and a txid
    answered contradictorily (present and missed at once, answered twice, or an
    impossible height) fails that one index to error. `missed_tx` is still only
    ever set from a well-formed miss for a requested txid; a missing entry stays
    an error. The per-index result stays aligned with the requested order.
  - the `nWaitRefreshIdle` documentation was corrected to the real contract
    (a bounded `try_lock` poll on a plain `boost::mutex`, clamped to 5 s; true
    means idle only because refresh was paused and stopped first). No code
    change was needed there; the timeout was already forwarded to epee's http
    client, which applies it to connect, send and receive. Supersedes
    `37776e23…` / `af74623a…`.
Earlier SHAs (`f38ee41d…`/`1b39c004…`, then `d5b903e3…`/`4aeb8443…`) are
superseded.

The NDK r27b zip hash is pinned in the Dockerfile (`NDK_SHA256`
`33e16af1a6bbabe12cad54b2117085c07eab7e4fa67cdd831805f0e94fd826c1`) and
checked with `sha256sum -c` before unpacking; the image build fails on a
mismatch. The same value is recorded to `/opt/ndk.sha256` for the manifest.
