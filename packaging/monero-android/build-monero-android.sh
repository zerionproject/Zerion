#!/usr/bin/env bash
# Reproducible Monero wallet2_api + minimal JNI build for one Android ABI.
# Builds official Monero (pinned tag) and its dependencies from source, then
# links the auditable JNI wrapper into libzmonero.so. No prebuilt Monero binary.
# /build/deps/<abi> and /build/monero are mountable caches so re-runs skip
# already-built dependencies. Fails hard on any error.
set -euo pipefail

# Build in a fixed, minimal environment. Settings inherited from the calling
# build service (compiler or linker flags, include and library search paths,
# make or CMake options, pkg-config paths, locale, umask, git configuration)
# could otherwise reach the compilers and change the output on one host only.
# Only the pinned inputs below are passed through; git reads no system or user
# configuration and HOME is an empty directory of the build.
if [ "${ZMONERO_CLEAN_ENV:-}" != "1" ]; then
  mkdir -p /build/home
  exec env -i ZMONERO_CLEAN_ENV=1 \
    PATH=/usr/bin:/bin HOME=/build/home LC_ALL=C TZ=UTC \
    GIT_CONFIG_NOSYSTEM=1 GIT_CONFIG_GLOBAL=/dev/null \
    ANDROID_NDK_HOME="${ANDROID_NDK_HOME}" ABI="${ABI:-arm64-v8a}" \
    OPENSSL_VERSION="${OPENSSL_VERSION}" SODIUM_VERSION="${SODIUM_VERSION}" \
    BOOST_VERSION="${BOOST_VERSION}" BOOST_UNDERSCORE="${BOOST_UNDERSCORE}" \
    MONERO_TAG="${MONERO_TAG}" MONERO_COMMIT="${MONERO_COMMIT}" \
    bash "$0" "$@"
fi
umask 022

ABI="${ABI:-arm64-v8a}"
API=24
NDK="${ANDROID_NDK_HOME}"
TC="${NDK}/toolchains/llvm/prebuilt/linux-x86_64"
JOBS="$(nproc)"
if [ "${JOBS}" -gt 4 ]; then JOBS=4; fi
# Every build embeds the same clock: OpenSSL writes its build date into
# libcrypto unless SOURCE_DATE_EPOCH is set, and the F-Droid build server
# sets a per-commit value, so the recipe pins one value of its own; two
# builds of the same inputs then produce the same bytes on every host.
export SOURCE_DATE_EPOCH=1735689600
OUT=/build/out/${ABI};   mkdir -p "${OUT}"
DEPS=/build/deps/${ABI}; mkdir -p "${DEPS}/lib" "${DEPS}/include"
SRC=/build/src/${ABI};   mkdir -p "${SRC}"

# The dependency and Monero build trees are reused between runs only when they
# were produced by this exact script. A cache left behind by an earlier revision
# of the recipe once produced a library that the committed recipe could not
# reproduce (the 3.0.10 libzmonero.so), so a cache without a matching stamp now
# aborts the build instead of being relinked silently. Remove /build/deps and
# /build/monero to rebuild from clean.
RECIPE_SHA="$(sha256sum "$0" | awk '{print $1}')"
check_recipe_stamp() {
  local dir="$1" stamp="$1/.recipe.sha256"
  if [ -f "${stamp}" ]; then
    [ "$(cat "${stamp}")" = "${RECIPE_SHA}" ] && return 0
    echo "STALE BUILD CACHE in ${dir}: built by a different revision of $(basename "$0"); remove it and rebuild from clean" >&2
    exit 4
  fi
  if [ -n "$(find "${dir}" -mindepth 1 -maxdepth 2 \( -name '*.a' -o -name '.git' \) -print -quit 2>/dev/null)" ]; then
    echo "UNSTAMPED BUILD CACHE in ${dir}: its recipe revision is unknown; remove it and rebuild from clean" >&2
    exit 4
  fi
  return 0
}
check_recipe_stamp "${DEPS}"
echo "${RECIPE_SHA}" > "${DEPS}/.recipe.sha256"

case "${ABI}" in
  arm64-v8a)   TRIPLE=aarch64-linux-android;    OSSL_ARCH=android-arm64;
               SODIUM_SCRIPT=android-armv8-a.sh; PAGE=16384 ;;
  armeabi-v7a) TRIPLE=armv7a-linux-androideabi; OSSL_ARCH=android-arm;
               SODIUM_SCRIPT=android-armv7-a.sh; PAGE=4096  ;;
  x86_64)      TRIPLE=x86_64-linux-android;      OSSL_ARCH=android-x86_64;
               SODIUM_SCRIPT=android-x86_64.sh;  PAGE=4096  ;;
  *) echo "unsupported ABI ${ABI}"; exit 2 ;;
esac
BINTRIPLE=$([ "${ABI}" = "armeabi-v7a" ] && echo arm-linux-androideabi || echo ${TRIPLE})

export ANDROID_NDK_HOME=${NDK}
export AR=${TC}/bin/llvm-ar
export RANLIB=${TC}/bin/llvm-ranlib
export STRIP=${TC}/bin/llvm-strip
export CC=${TC}/bin/${TRIPLE}${API}-clang
export CXX=${TC}/bin/${TRIPLE}${API}-clang++
export PATH=${TC}/bin:${PATH}

verify_sha256() {
  # Assert a downloaded source archive matches its pinned SHA-256 before it is
  # ever unpacked or compiled, then record it. Recording alone (the previous
  # behaviour) let a compromised mirror ship a changed input whose new hash was
  # silently accepted; comparing first makes a mismatch abort the build.
  local file="$1" expected="$2" got
  got="$(sha256sum "${file}" | awk '{print $1}')"
  if [ "${got}" != "${expected}" ]; then
    echo "SOURCE HASH MISMATCH for ${file}: got ${got} expected ${expected}" >&2
    exit 4
  fi
  echo "${got}  ${file}" | tee -a "${OUT}/SOURCES.sha256"
}

echo "=== [1/5] OpenSSL ${OPENSSL_VERSION} (${ABI}) ==="
if [ -f "${DEPS}/lib/libcrypto.a" ] && [ -f "${DEPS}/lib/libssl.a" ]; then
  echo "cached, skipping"
else
  cd ${SRC}
  [ -f openssl.tar.gz ] || curl -fsSL -o openssl.tar.gz https://www.openssl.org/source/openssl-${OPENSSL_VERSION}.tar.gz
  verify_sha256 openssl.tar.gz 603f5602e2eef00d77fbd429d34dcd5822bb301757a1bc9cdb24c670f1eb859a
  rm -rf openssl-${OPENSSL_VERSION}; tar xf openssl.tar.gz
  cd openssl-${OPENSSL_VERSION}
  ANDROID_NDK_ROOT=${NDK} ./Configure ${OSSL_ARCH} -D__ANDROID_API__=${API} \
    no-shared no-tests no-asm --prefix=${DEPS}
  make -j${JOBS} build_libs
  make install_dev
fi
[ -f "${DEPS}/lib/libcrypto.a" ] || { echo "OpenSSL install failed"; exit 3; }

echo "=== [2/5] libsodium ${SODIUM_VERSION} (${ABI}) ==="
if [ -f "${DEPS}/lib/libsodium.a" ]; then
  echo "cached, skipping"
else
  cd ${SRC}
  if [ ! -f sodium.tar.gz ]; then
    curl -fsSL -o sodium.tar.gz https://download.libsodium.org/libsodium/releases/libsodium-${SODIUM_VERSION}.tar.gz || {
      rm -f sodium.tar.gz
      curl -fsSL -o sodium.tar.gz https://download.libsodium.org/libsodium/releases/old/libsodium-${SODIUM_VERSION}.tar.gz
    }
  fi
  verify_sha256 sodium.tar.gz 018d79fe0a045cca07331d37bd0cb57b2e838c51bc48fd837a1472e50068bbea
  rm -rf libsodium-*/
  tar xf sodium.tar.gz
  cd libsodium-*/
  # libsodium's own NDK scripts set the correct arch/crypto flags.
  ./dist-build/${SODIUM_SCRIPT}
  cp -f libsodium-android-*/lib/libsodium.a ${DEPS}/lib/
  cp -rf libsodium-android-*/include/* ${DEPS}/include/
fi
[ -f "${DEPS}/lib/libsodium.a" ] || { echo "libsodium install failed"; exit 3; }

ICONV_VERSION=1.17
echo "=== [2b] libiconv ${ICONV_VERSION} (${ABI}) ==="
if [ -f "${DEPS}/lib/libiconv.a" ]; then
  echo "cached, skipping"
else
  cd ${SRC}
  [ -f iconv.tar.gz ] || curl -fsSL -o iconv.tar.gz \
    https://mirrors.kernel.org/gnu/libiconv/libiconv-${ICONV_VERSION}.tar.gz \
    || curl -fsSL -o iconv.tar.gz \
    https://ftp.gnu.org/pub/gnu/libiconv/libiconv-${ICONV_VERSION}.tar.gz
  verify_sha256 iconv.tar.gz 8f74213b56238c85a50a5329f77e06198771e70dd9a739779f4c02f65d971313
  rm -rf libiconv-${ICONV_VERSION}; tar xf iconv.tar.gz
  cd libiconv-${ICONV_VERSION}
  ./configure --host=${BINTRIPLE} --prefix=${DEPS} --disable-shared \
    --enable-static CC=${CC} AR=${AR} RANLIB=${RANLIB} CFLAGS="-fPIC"
  make -j${JOBS}
  make install
fi
[ -f "${DEPS}/lib/libiconv.a" ] || { echo "libiconv install failed"; exit 3; }

echo "=== [3/5] Boost ${BOOST_VERSION} (${ABI}) ==="
if ls ${DEPS}/lib/libboost_locale.a >/dev/null 2>&1; then
  echo "cached, skipping"
else
  cd ${SRC}
  [ -f boost.tar.bz2 ] || curl -fsSL -o boost.tar.bz2 https://archives.boost.io/release/${BOOST_VERSION}/source/boost_${BOOST_UNDERSCORE}.tar.bz2
  verify_sha256 boost.tar.bz2 cc4b893acf645c9d4b698e9a0f08ca8846aa5d6c68275c14c3e7949c24109454
  rm -rf boost_${BOOST_UNDERSCORE}; tar xf boost.tar.bz2
  cd boost_${BOOST_UNDERSCORE}
  ./bootstrap.sh --prefix=${DEPS}
  cat > user-config.jam <<EOF
using clang : android : ${CXX} : <archiver>${AR} <ranlib>${RANLIB} ;
EOF
  ./b2 -j${JOBS} --user-config=user-config.jam toolset=clang-android \
    --prefix=${DEPS} --build-dir=b2build \
    include=${DEPS}/include \
    --with-system --with-thread --with-filesystem --with-chrono \
    --with-date_time --with-regex --with-serialization --with-program_options \
    --with-locale boost.locale.icu=off boost.locale.iconv=on \
    boost.locale.posix=off boost.locale.std=off boost.locale.winapi=off \
    link=static runtime-link=static threading=multi \
    target-os=android cxxflags="-std=c++14 -fPIC -I${DEPS}/include" \
    linkflags="-L${DEPS}/lib -liconv" install
fi
[ -f "${DEPS}/lib/libboost_locale.a" ] || { echo "Boost locale build failed"; exit 3; }

EXPAT_VERSION=2.11.0
UNBOUND_VERSION=1.26.3
echo "=== [3a] expat ${EXPAT_VERSION} (${ABI}) ==="
if [ -f "${DEPS}/lib/libexpat.a" ]; then
  echo "cached, skipping"
else
  cd ${SRC}
  EXPAT_TAG=R_$(echo ${EXPAT_VERSION} | tr . _)
  [ -f expat.tar.bz2 ] || curl -fsSL -o expat.tar.bz2 \
    https://github.com/libexpat/libexpat/releases/download/${EXPAT_TAG}/expat-${EXPAT_VERSION}.tar.bz2
  verify_sha256 expat.tar.bz2 e4fad0deffe151dbb4ba23226211a4c607765bebfbe02772db3644a928482777
  rm -rf expat-${EXPAT_VERSION}; tar xf expat.tar.bz2
  cd expat-${EXPAT_VERSION}
  ./configure --host=${BINTRIPLE} --prefix=${DEPS} --disable-shared \
    --enable-static --without-docbook --without-examples --without-tests \
    CC=${CC} AR=${AR} RANLIB=${RANLIB} CFLAGS="-fPIC"
  make -j${JOBS}
  make install
fi
[ -f "${DEPS}/lib/libexpat.a" ] || { echo "expat install failed"; exit 3; }

echo "=== [3b] unbound ${UNBOUND_VERSION} (${ABI}) ==="
if [ -f "${DEPS}/lib/libunbound.a" ]; then
  echo "cached, skipping"
else
  cd ${SRC}
  [ -f unbound.tar.gz ] || curl -fsSL -o unbound.tar.gz \
    https://nlnetlabs.nl/downloads/unbound/unbound-${UNBOUND_VERSION}.tar.gz
  verify_sha256 unbound.tar.gz 9a5d920d9bfbfda561a9e14fad286f3d76906d037c5a152c75c895539da5df04
  rm -rf unbound-${UNBOUND_VERSION}; tar xf unbound.tar.gz
  cd unbound-${UNBOUND_VERSION}
  ./configure --host=${BINTRIPLE} --prefix=${DEPS} --disable-shared \
    --enable-static --disable-flto --with-pthreads \
    --with-ssl=${DEPS} --with-libexpat=${DEPS} \
    --without-pythonmodule --without-pyunbound \
    CC=${CC} AR=${AR} RANLIB=${RANLIB} CFLAGS="-fPIC" \
    ac_cv_func_getentropy=no
  make -j${JOBS}
  make install
fi
[ -f "${DEPS}/lib/libunbound.a" ] || { echo "unbound install failed"; exit 3; }

ZMQ_VERSION=4.3.5
echo "=== [3c] libzmq ${ZMQ_VERSION} (${ABI}) ==="
if [ -f "${DEPS}/lib/libzmq.a" ]; then
  echo "cached, skipping"
else
  cd ${SRC}
  [ -f zmq.tar.gz ] || curl -fsSL -o zmq.tar.gz \
    https://github.com/zeromq/libzmq/releases/download/v${ZMQ_VERSION}/zeromq-${ZMQ_VERSION}.tar.gz
  verify_sha256 zmq.tar.gz 6653ef5910f17954861fe72332e68b03ca6e4d9c7160eb3a8de5a5a913bfab43
  rm -rf zeromq-${ZMQ_VERSION}; tar xf zmq.tar.gz
  cd zeromq-${ZMQ_VERSION}
  ./configure --host=${BINTRIPLE} --prefix=${DEPS} --disable-shared \
    --enable-static --without-docs --disable-perf --disable-curve-keygen \
    --disable-Werror --disable-libunwind \
    CC=${CC} CXX=${CXX} AR=${AR} RANLIB=${RANLIB} \
    CFLAGS="-fPIC" CXXFLAGS="-fPIC" LIBS="-latomic"
  make -j${JOBS}
  make install
fi
[ -f "${DEPS}/lib/libzmq.a" ] || { echo "libzmq install failed"; exit 3; }

echo "=== [4/5] Monero ${MONERO_TAG} (${MONERO_COMMIT}) (${ABI}) ==="
cd /build
mkdir -p monero
check_recipe_stamp /build/monero
if [ ! -d monero/.git ]; then
  find monero -mindepth 1 -delete 2>/dev/null || true
  git clone --recursive --branch ${MONERO_TAG} --depth 1 \
    https://github.com/monero-project/monero.git monero
fi
echo "${RECIPE_SHA}" > /build/monero/.recipe.sha256
cd monero
GOT_COMMIT="$(git rev-parse HEAD)"
echo "monero HEAD=${GOT_COMMIT} expected=${MONERO_COMMIT}"
[ "${GOT_COMMIT}" = "${MONERO_COMMIT}" ] || { echo "MONERO COMMIT MISMATCH"; exit 3; }
git submodule sync && git submodule update --init --force --recursive
# Documented minimal patch: disable RandomX's aarch64 JIT so it uses the
# interpreter fallback. A daemon-trusting light wallet never executes RandomX
# proof-of-work (only randomx_get_flags is called, which the fallback provides),
# and the aarch64 JIT template carries an out-of-range conditional branch that
# cannot be linked into a library this large. This does not touch Monero source.
RANDOMX_COMMON=/build/monero/external/randomx/src/common.hpp
if grep -q '^#elif defined(__aarch64__)$' "${RANDOMX_COMMON}"; then
  sed -i 's|^#elif defined(__aarch64__)$|#elif defined(__aarch64__) \&\& 0 // Zerion: RandomX interpreter only|' "${RANDOMX_COMMON}"
fi
# Companion patch: the aarch64 JIT sources reference JitCompilerA64, which the
# common.hpp change removes, so they must not be compiled. Drop them from the
# RandomX source list (the interpreter fallback replaces them).
RANDOMX_CMAKE=/build/monero/external/randomx/CMakeLists.txt
sed -i '/src\/jit_compiler_a64_static\.S/d' "${RANDOMX_CMAKE}"
sed -i 's|src/jit_compiler_a64\.cpp)|)|' "${RANDOMX_CMAKE}"
# Both patches must be present exactly once; fail the build if either drifted,
# so the interpreter-only RandomX change can never silently change.
PATCH_COUNT=$(grep -c 'aarch64__) && 0 // Zerion' "${RANDOMX_COMMON}")
[ "${PATCH_COUNT}" = "1" ] || { echo "RandomX common.hpp patch count=${PATCH_COUNT} (expected 1)"; exit 4; }
if grep -q '^#elif defined(__aarch64__)$' "${RANDOMX_COMMON}"; then
  echo "unpatched aarch64 RandomX JIT line still present"; exit 4;
fi
if grep -q 'jit_compiler_a64' "${RANDOMX_CMAKE}"; then
  echo "RandomX a64 JIT sources still in CMake source list"; exit 4;
fi
echo "RandomX interpreter patches verified (common.hpp + CMakeLists)"
# Documented minimal patch: the wallet API refresh thread refreshes
# the transaction history whenever it finds it empty, while the API caller
# refreshes it explicitly before reading it. Both rebuild the same
# TransactionInfo objects under the history lock, so a caller iterating the
# objects it just obtained could dereference objects the refresh thread had
# deleted in between. The refresh thread no longer touches the history; the
# API caller (the JNI shim) is its only reader and its only writer.
WALLET_API_CPP=/build/monero/src/wallet/api/wallet.cpp
if grep -q 'if (m_history->count() == 0) {' "${WALLET_API_CPP}"; then
  sed -i 's|if (m_history->count() == 0) {|if (false) { // Zerion: history is refreshed only by the API caller|' "${WALLET_API_CPP}"
fi
PATCH_COUNT=$(grep -c 'Zerion: history is refreshed only by the API caller' "${WALLET_API_CPP}")
[ "${PATCH_COUNT}" = "1" ] || { echo "wallet.cpp history patch count=${PATCH_COUNT} (expected 1)"; exit 4; }
if grep -q 'if (m_history->count() == 0) {' "${WALLET_API_CPP}"; then
  echo "unpatched refresh-thread history refresh still present"; exit 4;
fi
echo "wallet.cpp refresh-thread history patch verified"
# Documented minimal patch: the shim reads two private members of
# the wallet API, the refresh mutex the history gate serialises on and the
# constructed transactions whose change it reports. Instead of redefining
# the access specifier around the headers, both classes declare the shim's
# accessor struct a friend, so every translation unit compiles the same
# class definition. Each patch must apply exactly once.
WALLET_API_H=/build/monero/src/wallet/api/wallet.h
PENDING_TX_H=/build/monero/src/wallet/api/pending_transaction.h
if ! grep -q 'friend struct ZerionWalletAccess;' "${WALLET_API_H}"; then
  sed -i '/^class WalletImpl : public Wallet$/{n;s/^{$/{\n    friend struct ZerionWalletAccess;/}' "${WALLET_API_H}"
fi
if ! grep -q 'friend struct ZerionWalletAccess;' "${PENDING_TX_H}"; then
  sed -i '/^class PendingTransactionImpl : public PendingTransaction$/{n;s/^{$/{\n    friend struct ZerionWalletAccess;/}' "${PENDING_TX_H}"
fi
for H in "${WALLET_API_H}" "${PENDING_TX_H}"; do
  PATCH_COUNT=$(grep -c 'friend struct ZerionWalletAccess;' "${H}")
  [ "${PATCH_COUNT}" = "1" ] || { echo "friend patch count=${PATCH_COUNT} in ${H} (expected 1)"; exit 4; }
done
echo "wallet API friend patches verified (wallet.h + pending_transaction.h)"
# Documented minimal patch: epee's HTTP client collects a whole response body
# in memory and trusts the node for its size, so a node could answer a wallet
# request with a body of any length. The wallet talks to a node the user chose,
# over Tor. The client now refuses a Content-Length over the cap of the request
# before reading the body and stops a body (sized, chunked or connection-close)
# once it would exceed that cap; the request fails and the wallet retries as
# for any other node error. The cap depends on the request the wallet made:
# 128 MiB for the binary endpoints (*.bin) and the transaction fetch
# (/gettransactions), whose honest replies can be large (a get_blocks.bin
# chunk is bounded by FIND_BLOCKCHAIN_SUPPLEMENT_MAX_SIZE, 100 MiB, plus its
# output indices); 1 MiB for the JSON-RPC methods whose replies are a few
# hundred bytes of metadata (get_version, get_info, get_fee_estimate,
# hard_fork_info, the block header lookups and the RPC access methods); 64 MiB
# for every other request (the JSON-RPC output distribution and histogram, the
# block header range, the transaction pool and the small JSON endpoints). The
# JSON-RPC method is read from the request body the wallet built, never from
# the reply. Each patch must apply exactly once.
EPEE_HTTP_H=/build/monero/contrib/epee/include/net/http_client.h
cat > /build/zerion_body_cap.inc <<'ZERION_EOF'
			size_t m_zerion_body_cap = (size_t) 128 * 1024 * 1024; // Zerion: bounded response body
			static size_t zerion_body_cap_for(const boost::string_ref uri, const boost::string_ref body)
			{
				const size_t large = (size_t) 128 * 1024 * 1024;
				const size_t medium = (size_t) 64 * 1024 * 1024;
				const size_t small = (size_t) 1024 * 1024;
				const std::string u(uri.data(), uri.size());
				if (u.size() >= 4 && u.compare(u.size() - 4, 4, ".bin") == 0) return large;
				if (u == "/gettransactions" || u == "/get_transactions") return large;
				if (u != "/json_rpc") return medium;
				const std::string b(body.data(), body.size());
				const size_t key = b.find("\"method\"");
				if (key == std::string::npos) return medium;
				const size_t q1 = b.find('"', key + 8);
				if (q1 == std::string::npos) return medium;
				const size_t q2 = b.find('"', q1 + 1);
				if (q2 == std::string::npos) return medium;
				const std::string method = b.substr(q1 + 1, q2 - q1 - 1);
				static const char* const small_methods[] = {
					"get_version", "get_info", "get_fee_estimate", "hard_fork_info",
					"getblockheaderbyheight", "get_block_header_by_height",
					"getlastblockheader", "get_last_block_header",
					"getblockcount", "get_block_count",
					"rpc_access_info", "rpc_access_submit_nonce"
				};
				for (const char* const m : small_methods)
					if (method == m) return small;
				return medium;
			}
ZERION_EOF
if ! grep -q 'Zerion: bounded response body' "${EPEE_HTTP_H}"; then
  sed -i "/^\t*size_t m_len_in_remain;/r /build/zerion_body_cap.inc" "${EPEE_HTTP_H}"
  sed -i "/inline bool invoke(const boost::string_ref uri, const boost::string_ref method, const boost::string_ref body/{n;n;s|^\(\t*\)CRITICAL_REGION_LOCAL(m_lock);|&\n\1m_zerion_body_cap = zerion_body_cap_for(uri, body); // Zerion: bounded response body|}" "${EPEE_HTTP_H}"
  sed -i "s|^\(\t*\)m_response_info.m_body += piece_of_transfer;|\1if (m_response_info.m_body.size() + piece_of_transfer.size() > m_zerion_body_cap) { LOG_ERROR(\"response body over the cap of this request, closing\"); m_state = reciev_machine_state_error; return false; } // Zerion: bounded response body\n\1m_response_info.m_body += piece_of_transfer;|" "${EPEE_HTTP_H}"
  sed -i "s|^\(\t*\)\tcontent_len_valid = string_tools::get_xtype_from_string(m_len_in_summary, m_response_info.m_header_info.m_content_length);|&\n\1if (content_len_valid \&\& m_len_in_summary > m_zerion_body_cap) { LOG_ERROR(\"Content-Length over the cap of this request, refusing\"); m_state = reciev_machine_state_error; return false; } // Zerion: bounded response body|" "${EPEE_HTTP_H}"
fi
PATCH_COUNT=$(grep -c 'Zerion: bounded response body' "${EPEE_HTTP_H}")
[ "${PATCH_COUNT}" = "4" ] || { echo "epee http_client.h body cap patch count=${PATCH_COUNT} (expected 4)"; exit 4; }
grep -q 'static size_t zerion_body_cap_for(const boost::string_ref uri, const boost::string_ref body)' "${EPEE_HTTP_H}" || { echo "epee body cap helper missing"; exit 4; }
grep -q 'm_zerion_body_cap = zerion_body_cap_for(uri, body);' "${EPEE_HTTP_H}" || { echo "epee body cap not set in invoke"; exit 4; }
grep -q 'm_body.size() + piece_of_transfer.size() > m_zerion_body_cap' "${EPEE_HTTP_H}" || { echo "epee body cap patch missing in handle_target_data"; exit 4; }
grep -q 'content_len_valid && m_len_in_summary > m_zerion_body_cap' "${EPEE_HTTP_H}" || { echo "epee body cap patch missing in header analysis"; exit 4; }
echo "epee HTTP response body cap patch verified (http_client.h, per-request caps)"
# Documented minimal patch: the same client fills two more buffers from the
# node before any body is counted: the reply header, collected until its blank
# line, and the size line of a chunk, collected until its line end. Neither had
# a limit, so a node could send a header or a size line that never ends. A
# reply header over 64 KiB and a chunk size line over 1 KiB now fail the
# request like any other node error. The chunk buffer also starts empty for
# every chunked reply, so what a failed reply left in it cannot break the next
# one. Each patch must apply exactly once.
if ! grep -q 'Zerion: bounded response header' "${EPEE_HTTP_H}"; then
  sed -i 's~^\(\t*\)std::string::size_type pos = m_header_cache.find(".r.n.r.n");$~&\n\1if ((pos == std::string::npos ? m_header_cache.size() : pos) > (size_t) 64 * 1024) { LOG_ERROR("response header over the cap"); m_state = reciev_machine_state_error; return false; } // Zerion: bounded response header~' "${EPEE_HTTP_H}"
  sed -i 's~^\(\t\t\t\t\t\)m_chunked_state = http_chunked_state_chunk_head;$~&\n\1m_chunked_cache.clear(); // Zerion: fresh chunk cache per reply~' "${EPEE_HTTP_H}"
  sed -i 's~^\(\t*\)if(!get_chunk_head(m_chunked_cache, m_len_in_remain, is_matched))$~\1if(!get_chunk_head(m_chunked_cache, m_len_in_remain, is_matched) || (!is_matched \&\& m_chunked_cache.size() > (size_t) 1024)) // Zerion: bounded chunk size line~' "${EPEE_HTTP_H}"
fi
PATCH_COUNT=$(grep -c 'Zerion: bounded response header' "${EPEE_HTTP_H}")
[ "${PATCH_COUNT}" = "1" ] || { echo "epee http_client.h header cap patch count=${PATCH_COUNT} (expected 1)"; exit 4; }
PATCH_COUNT=$(grep -c 'Zerion: fresh chunk cache per reply' "${EPEE_HTTP_H}")
[ "${PATCH_COUNT}" = "1" ] || { echo "epee http_client.h chunk cache reset patch count=${PATCH_COUNT} (expected 1)"; exit 4; }
PATCH_COUNT=$(grep -c 'Zerion: bounded chunk size line' "${EPEE_HTTP_H}")
[ "${PATCH_COUNT}" = "1" ] || { echo "epee http_client.h chunk size line cap patch count=${PATCH_COUNT} (expected 1)"; exit 4; }
grep -qF '(pos == std::string::npos ? m_header_cache.size() : pos) > (size_t) 64 * 1024' "${EPEE_HTTP_H}" || { echo "epee header cap patch missing in handle_header"; exit 4; }
grep -qF '(!is_matched && m_chunked_cache.size() > (size_t) 1024)' "${EPEE_HTTP_H}" || { echo "epee chunk size line cap patch missing in handle_body_body_chunked"; exit 4; }
echo "epee HTTP response header and chunk size line cap patches and chunk cache reset verified (http_client.h)"
MB=/build/monero/build/${ABI}
# Dependencies are built; drop the cross compilers from the environment so
# Monero's translations ExternalProject (which has no toolchain file) builds its
# host generate_translations_header tool with the host gcc instead of the NDK
# clang. The main Monero build sets its compiler from the toolchain file, so it
# is unaffected.
unset CC CXX AR RANLIB
if [ ! -f "${MB}/lib/libwallet_api.a" ]; then
  rm -rf ${MB}; mkdir -p ${MB}; cd ${MB}
  cmake ../.. \
    -DCMAKE_TOOLCHAIN_FILE=${NDK}/build/cmake/android.toolchain.cmake \
    -DANDROID_ABI=${ABI} -DANDROID_PLATFORM=android-${API} \
    -DCMAKE_BUILD_TYPE=Release \
    -DCMAKE_FIND_ROOT_PATH=${DEPS} -DCMAKE_PREFIX_PATH=${DEPS} \
    -DCMAKE_FIND_ROOT_PATH_MODE_INCLUDE=BOTH \
    -DCMAKE_FIND_ROOT_PATH_MODE_LIBRARY=BOTH \
    -DBUILD_GUI_DEPS=ON -DBUILD_TESTS=OFF \
    -DSTATIC=ON -DUSE_DEVICE_TREZOR=OFF -DBUILD_TAG="android" \
    -DBoost_NO_BOOST_CMAKE=ON -DBoost_NO_SYSTEM_PATHS=ON -DBOOST_ROOT=${DEPS} \
    -DBoost_INCLUDE_DIR=${DEPS}/include -DBoost_LIBRARY_DIR=${DEPS}/lib \
    -DOPENSSL_ROOT_DIR=${DEPS} -DOPENSSL_USE_STATIC_LIBS=ON \
    -DOPENSSL_INCLUDE_DIR=${DEPS}/include \
    -DOPENSSL_SSL_LIBRARY=${DEPS}/lib/libssl.a \
    -DOPENSSL_CRYPTO_LIBRARY=${DEPS}/lib/libcrypto.a \
    -DSODIUM_LIBRARY=${DEPS}/lib/libsodium.a \
    -DSODIUM_INCLUDE_DIR=${DEPS}/include \
    -DUNBOUND_INCLUDE_DIR=${DEPS}/include \
    -DUNBOUND_LIBRARIES=${DEPS}/lib/libunbound.a \
    -DEXPAT_INCLUDE_DIR=${DEPS}/include \
    -DEXPAT_LIBRARY=${DEPS}/lib/libexpat.a \
    -DZMQ_INCLUDE_PATH=${DEPS}/include \
    -DZMQ_LIB=${DEPS}/lib/libzmq.a \
    -DICONV_INCLUDE_DIR=${DEPS}/include \
    -DICONV_LIBRARIES=${DEPS}/lib/libiconv.a \
    -DCMAKE_C_FLAGS="-Wl,-z,max-page-size=${PAGE}" \
    -DCMAKE_CXX_FLAGS="-Wl,-z,max-page-size=${PAGE}"
  make -j${JOBS} wallet_api
fi
[ -f "${MB}/lib/libwallet_api.a" ] || { echo "Monero wallet_api build failed"; exit 3; }
cd /build

echo "=== [5/5] link libzmonero.so (${ABI}) ==="
export CXX=${TC}/bin/${TRIPLE}${API}-clang++
MONERO=/build/monero
# The Monero archives are linked in a fixed order. Directory enumeration order
# is a property of the host filesystem, and lld lays the output out in input
# order, so an unsorted find gave a different libzmonero.so on every host even
# with byte-identical inputs. The list below is the order that produced the
# published hashes; a Monero upgrade that adds or removes an archive must
# update it, which the set comparison enforces.
LIBS=""
for lib in \
  lib/libwallet_api.a lib/libwallet.a \
  external/db_drivers/liblmdb/liblmdb.a external/easylogging++/libeasylogging.a \
  external/randomx/librandomx.a contrib/epee/src/libepee.a \
  src/multisig/libmultisig.a src/cryptonote_basic/libcryptonote_format_utils_basic.a \
  src/cryptonote_basic/libcryptonote_basic.a src/mnemonics/libmnemonics.a \
  src/libversion.a src/cryptonote_core/libcryptonote_core.a \
  src/blockchain_db/libblockchain_db.a src/ringct/libringct_basic.a \
  src/ringct/libringct.a src/blocks/libblocks.a src/checkpoints/libcheckpoints.a \
  src/crypto/libcncrypto.a src/hardforks/libhardforks.a \
  src/device_trezor/libdevice_trezor.a src/rpc/librpc_base.a \
  src/device/libdevice.a src/net/libnet.a src/common/libcommon.a; do
  [ -f "${MB}/${lib}" ] || { echo "pinned Monero archive missing: ${lib}"; exit 3; }
  LIBS="${LIBS} ${MB}/${lib}"
done
FOUND=$(find ${MB} -name '*.a' | sort | tr '\n' ' ')
PINNED=$(echo ${LIBS} | tr ' ' '\n' | sort | tr '\n' ' ')
[ "${FOUND}" = "${PINNED}" ] || {
  echo "Monero archive set changed; update the pinned link order"
  echo "found:  ${FOUND}"; echo "pinned: ${PINNED}"; exit 3; }
${CXX} -shared -fPIC -O2 -fvisibility=hidden -std=c++17 \
  -Wl,-z,max-page-size=${PAGE} -Wl,-z,common-page-size=${PAGE} \
  -I${MONERO}/src -I${MONERO}/src/wallet/api \
  -I${MONERO}/external -I${MONERO}/external/easylogging++ \
  -I${MONERO}/external/rapidjson/include -I${MONERO}/external/supercop/include \
  -I${MONERO}/contrib/epee/include \
  -I${MB}/generated_include -I${MB} \
  -I${DEPS}/include \
  /build/jni/zmonero.cpp \
  -Wl,--start-group ${LIBS} -Wl,--end-group \
  ${DEPS}/lib/libboost_*.a ${DEPS}/lib/libsodium.a \
  ${DEPS}/lib/libunbound.a ${DEPS}/lib/libexpat.a ${DEPS}/lib/libiconv.a \
  ${DEPS}/lib/libssl.a ${DEPS}/lib/libcrypto.a \
  -llog -latomic -static-libstdc++ \
  -Wl,--version-script=/build/jni/zmonero.map -Wl,--exclude-libs,ALL \
  -o ${OUT}/libzmonero.so
${STRIP} --strip-unneeded ${OUT}/libzmonero.so
# The version script keeps every symbol of the statically linked archives
# (OpenSSL, Boost, libsodium, unbound, expat, the C++ runtime and Monero
# itself) local, so only the JNI entry points are exported and no other
# library in the process can resolve or interpose those symbols. The build
# refuses a library that exports anything else.
EXPORTED=$(${TC}/bin/llvm-nm -D --defined-only ${OUT}/libzmonero.so | awk '{print $3}')
OTHER=$(echo "${EXPORTED}" | grep -v -E '^(JNI_OnLoad|JNI_OnUnload|Java_com_professor_zerion_android_vault_wallet_xmr_NativeMonero_)' | grep -c . || true)
JNI_COUNT=$(echo "${EXPORTED}" | grep -c -E '^(JNI_OnLoad|JNI_OnUnload|Java_com_professor_zerion_android_vault_wallet_xmr_NativeMonero_)' || true)
[ "${OTHER}" = "0" ] || { echo "libzmonero.so exports ${OTHER} symbols outside the JNI surface"; echo "${EXPORTED}" | grep -v -E '^(JNI_OnLoad|JNI_OnUnload|Java_com_professor_zerion_android_vault_wallet_xmr_NativeMonero_)' | head -20; exit 5; }
[ "${JNI_COUNT}" -ge 1 ] || { echo "libzmonero.so exports no JNI entry point"; exit 5; }
echo "exports: ${JNI_COUNT} JNI entry points, nothing else"
# Fingerprint of this build: tools, host facts, the optional Monero features
# CMake settled on, and the SHA-256 of every archive that went into the link.
# A host whose library differs from the pinned value can be compared with the
# reference build stage by stage from its own log (the Gradle gate prints this
# file when it refuses a library). Nothing here is part of the library.
{
  echo "libzmonero.so ${ABI} $(sha256sum ${OUT}/libzmonero.so | cut -d' ' -f1)"
  echo "host $(uname -srm) nproc=$(nproc) umask=$(umask)"
  echo "tools cmake=$(cmake --version | head -1 | cut -d' ' -f3) make=$(make --version | head -1 | cut -d' ' -f3) perl=$(perl -e 'print $^V') git=$(git --version | cut -d' ' -f3) $(python3 --version 2>&1)"
  echo "clang $(${CXX} --version | head -1)"
  echo "map jni/zmonero.map $(sha256sum /build/jni/zmonero.map | cut -d' ' -f1)"
  grep -E '^(HIDAPI|Readline|Backtrace|CCACHE|LRELEASE|USE_READLINE|USE_CCACHE|STACK_TRACE|ARCH|BUILD_TAG)[A-Za-z_]*:' ${MB}/CMakeCache.txt | LC_ALL=C sort | sed 's/^/monero-cmake /' || true
  for a in $(cd ${DEPS}/lib && ls *.a | LC_ALL=C sort); do
    echo "dep ${a} $(sha256sum ${DEPS}/lib/${a} | cut -d' ' -f1)"
  done
  for lib in ${LIBS}; do
    echo "monero ${lib#${MB}/} $(sha256sum ${lib} | cut -d' ' -f1)"
  done
} > ${OUT}/buildinfo.txt
echo "=== RESULT (${ABI}) ==="
ls -la ${OUT}/libzmonero.so
sha256sum ${OUT}/libzmonero.so | tee ${OUT}/libzmonero.so.sha256
${TC}/bin/llvm-readelf -l ${OUT}/libzmonero.so | grep -m1 LOAD || true
echo "BUILD OK ${ABI}"
