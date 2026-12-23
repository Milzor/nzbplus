#!/usr/bin/env bash
# Builds the post-processing executables for NZB+ from pinned, checksummed sources:
#   par2cmdline-turbo -> app/src/main/jniLibs/<abi>/libpar2.so
#   unrar (RARLAB)    -> app/src/main/jniLibs/<abi>/libunrar.so
# They are PIE executables (not shared libraries); the .so name is only there so Android
# installs them into nativeLibraryDir, from where the app can execute them.
#
# Usage:
#   tools/native/build.sh            build Android binaries for all ABIs
#   tools/native/build.sh android    same
#   tools/native/build.sh host       build macOS/Linux binaries for the :core tests
#                                    (and fetch RARLAB's rar for macOS to create test archives)
#
# Environment:
#   NZBPLUS_NATIVE_BUILD   work dir outside git (default ~/.cache/nzbplus-native)
#   ANDROID_HOME           Android SDK (default /opt/homebrew/share/android-commandlinetools)
#   ANDROID_NDK_HOME       NDK dir (default $ANDROID_HOME/ndk/$NDK_VERSION)
set -euo pipefail

PAR2_VERSION=1.5.0
PAR2_URL="https://github.com/animetosho/par2cmdline-turbo/releases/download/v${PAR2_VERSION}/par2cmdline-turbo-${PAR2_VERSION}.tar.xz"
PAR2_SHA256=035584144d3ac3b08fb5d7d4b844f60cf97404b6469f6aed7d9b9430a25bef0e

UNRAR_VERSION=7.3.3
UNRAR_URL="https://www.rarlab.com/rar/unrarsrc-${UNRAR_VERSION}.tar.gz"
UNRAR_SHA256=d4221a218c58be33154e0aba4249b6f5eb022e9f72fa7ba3d61906f63be8c970

# Only used on the host to create test archives; never shipped.
RAR_MACOS_URL="https://www.rarlab.com/rar/rarmacos-arm64-730.tar.gz"
RAR_MACOS_SHA256=c13cb0b0c28c20c2665183641cb98e603208f4ed0bce25eadaffa757ef4c2a49
# RAR 7 can no longer create RAR4 archives; 6.24 is used for the old-style (.rar/.r00) fixtures.
RAR6_MACOS_URL="https://www.rarlab.com/rar/rarmacos-arm-624.tar.gz"
RAR6_MACOS_SHA256=dabe335834fb5f0fc236f03ba0d12c19fad7243cc56b980db61201ff94d84795

NDK_VERSION=30.0.16248370
API=29
ABIS=(arm64-v8a x86_64)

ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
WORK="${NZBPLUS_NATIVE_BUILD:-$HOME/.cache/nzbplus-native}"
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-/opt/homebrew/share/android-commandlinetools}}"
NDK="${ANDROID_NDK_HOME:-$SDK/ndk/$NDK_VERSION}"
JOBS="$(getconf _NPROCESSORS_ONLN 2>/dev/null || echo 4)"

sha256() { if command -v sha256sum >/dev/null; then sha256sum "$1" | cut -d' ' -f1; else shasum -a 256 "$1" | cut -d' ' -f1; fi; }

fetch() { # url sha256 -> prints local path
  local url=$1 sum=$2 file="$WORK/src/$(basename "$1")"
  mkdir -p "$WORK/src"
  if [[ ! -f $file ]] || [[ $(sha256 "$file") != "$sum" ]]; then
    curl -fsSL -o "$file.part" "$url"
    mv "$file.part" "$file"
  fi
  local got; got=$(sha256 "$file")
  if [[ $got != "$sum" ]]; then
    echo "checksum mismatch for $file: $got != $sum" >&2
    exit 1
  fi
  echo "$file"
}

unpack() { # tarball destdir -> fresh copy of the sources in destdir
  rm -rf "$2"
  mkdir -p "$2"
  tar -xf "$1" -C "$2" --strip-components=1
}

host_tag() {
  case "$(uname -s)" in
    Darwin) echo darwin-x86_64 ;;
    Linux) echo linux-x86_64 ;;
    *) echo "unsupported host $(uname -s)" >&2; exit 1 ;;
  esac
}

triple() {
  case "$1" in
    arm64-v8a) echo aarch64-linux-android ;;
    x86_64) echo x86_64-linux-android ;;
    *) echo "unknown abi $1" >&2; exit 1 ;;
  esac
}

build_par2() { # name cc cxx ar ranlib host cflags ldflags out [make args...]
  local name=$1 cc=$2 cxx=$3 ar=$4 ranlib=$5 host=$6 cflags=$7 ldflags=$8 out=$9
  shift 9
  local makeArgs=("$@")
  local dir="$WORK/build/$name/par2"
  unpack "$PAR2_TARBALL" "$dir"
  (
    cd "$dir"
    local hostArg=()
    [[ -n $host ]] && hostArg=(--host="$host")
    CC="$cc" CXX="$cxx" AR="$ar" RANLIB="$ranlib" \
      CFLAGS="$cflags" CXXFLAGS="$cflags" LDFLAGS="$ldflags" \
      ./configure "${hostArg[@]}" --disable-dependency-tracking >configure.log 2>&1 \
      || { tail -30 configure.log; exit 1; }
    make -j"$JOBS" par2 ${makeArgs[@]+"${makeArgs[@]}"} >make.log 2>&1 || { tail -40 make.log; exit 1; }
  )
  cp "$dir/par2" "$out"
}

build_unrar() { # name cxx cxxflags ldflags strip out
  local name=$1 cxx=$2 cxxflags=$3 ldflags=$4 strip=$5 out=$6
  local dir="$WORK/build/$name/unrar"
  unpack "$UNRAR_TARBALL" "$dir"
  (
    cd "$dir"
    make -j"$JOBS" unrar CXX="$cxx" STRIP="$strip" \
      CXXFLAGS="-std=c++11 -Wno-logical-op-parentheses -Wno-switch -Wno-dangling-else $cxxflags" \
      LDFLAGS="-pthread $ldflags" >make.log 2>&1 || { tail -40 make.log; exit 1; }
  )
  cp "$dir/unrar" "$out"
}

build_android() {
  [[ -d $NDK ]] || { echo "NDK $NDK_VERSION not found at $NDK" >&2; exit 1; }
  local tc="$NDK/toolchains/llvm/prebuilt/$(host_tag)/bin"
  local cflags="-O2 -fPIE -fstack-protector-strong -ffunction-sections -fdata-sections"
  local ldflags="-pie -static-libstdc++ -Wl,--gc-sections -Wl,-z,max-page-size=16384 -s"
  for abi in "${ABIS[@]}"; do
    local t; t=$(triple "$abi")
    local cc="$tc/${t}${API}-clang" cxx="$tc/${t}${API}-clang++"
    local out="$ROOT/app/src/main/jniLibs/$abi"
    mkdir -p "$out"
    echo "== $abi: par2cmdline-turbo $PAR2_VERSION"
    # par2's Makefile adds -lstdc++, which in the NDK means libc++_shared; drop it so
    # -static-libstdc++ applies and the binary only needs bionic.
    build_par2 "$abi" "$cc" "$cxx" "$tc/llvm-ar" "$tc/llvm-ranlib" "$t" "$cflags" "$ldflags" "$out/libpar2.so" \
      'par2_LDADD=libpar2.a $(PTHREAD_LIBS) $(LDFLAGS_LIBATOMIC)'
    if "$tc/llvm-readelf" -d "$out/libpar2.so" "$out/libunrar.so" | grep -q 'libc++_shared'; then
      echo "$abi: binaries must not depend on libc++_shared.so" >&2
      exit 1
    fi
    echo "== $abi: unrar $UNRAR_VERSION"
    build_unrar "$abi" "$cxx" "$cflags" "$ldflags" "$tc/llvm-strip" "$out/libunrar.so"
    "$tc/llvm-strip" --strip-all "$out/libpar2.so" "$out/libunrar.so"
    "$tc/llvm-readelf" -d "$out/libpar2.so" "$out/libunrar.so" | grep NEEDED | sort -u
    ls -l "$out"
  done
}

build_host() {
  local out="$WORK/host/bin"
  mkdir -p "$out"
  echo "== host: par2cmdline-turbo $PAR2_VERSION"
  build_par2 host cc c++ ar ranlib "" "-O2" "" "$out/par2"
  echo "== host: unrar $UNRAR_VERSION"
  build_unrar host c++ "-O2" "" strip "$out/unrar"
  if [[ $(uname -s) == Darwin ]]; then
    local rar; rar=$(fetch "$RAR_MACOS_URL" "$RAR_MACOS_SHA256")
    local dir="$WORK/host/rar"
    unpack "$rar" "$dir"
    ln -sf "$dir/rar" "$out/rar"
    local rar6; rar6=$(fetch "$RAR6_MACOS_URL" "$RAR6_MACOS_SHA256")
    unpack "$rar6" "$WORK/host/rar6"
    ln -sf "$WORK/host/rar6/rar" "$out/rar6"
  fi
  ls -l "$out"
  echo "Tests pick these up via NZBPLUS_NATIVE_BIN=$out (that is also the default)."
}

PAR2_TARBALL=$(fetch "$PAR2_URL" "$PAR2_SHA256")
UNRAR_TARBALL=$(fetch "$UNRAR_URL" "$UNRAR_SHA256")

case "${1:-android}" in
  android) build_android ;;
  host) build_host ;;
  all) build_android; build_host ;;
  *) echo "usage: $0 [android|host|all]" >&2; exit 1 ;;
esac
