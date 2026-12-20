#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
TARGET="${1:?android, ios, linux, linux-arm64, windows, windows-arm64, macos-arm64 or macos-x86_64}"
CACHE="${CORES_CACHE:-$ROOT/build/cores}"

digest() {
  if command -v sha256sum >/dev/null 2>&1; then sha256sum "$1"; else shasum -a 256 "$1"; fi | awk '{print $1}'
}

fetch() {
  local name=$1 asset=$2 repo tag dir base want
  read -r repo tag < <(awk -v n="$name" '$1 == n { print $2, $3 }' "$ROOT/tools/cores.txt")
  [ -n "${tag:-}" ] || { echo "$name is not in tools/cores.txt" >&2; exit 1; }
  dir="$CACHE/$repo/$tag"
  base="https://github.com/$repo/releases/download/$tag"
  mkdir -p "$dir"
  [ -s "$dir/SHA256SUMS" ] || curl -fsSL --retry 3 -o "$dir/SHA256SUMS" "$base/SHA256SUMS"
  want=$(awk -v a="$asset" '$2 == a || $2 == "*" a { print $1 }' "$dir/SHA256SUMS")
  [ -n "$want" ] || { echo "$asset is not in $repo $tag" >&2; exit 1; }
  if [ ! -s "$dir/$asset" ] || [ "$(digest "$dir/$asset")" != "$want" ]; then
    curl -fsSL --retry 3 -o "$dir/$asset" "$base/$asset"
    [ "$(digest "$dir/$asset")" = "$want" ] || { echo "$asset from $repo $tag does not match its checksum" >&2; exit 1; }
  fi
  printf '%s\n' "$dir/$asset"
}

fetch_geo() {
  local asset=$1 repo tag dir base want
  read -r repo tag < <(awk '$1 == "geo" { print $2, $3 }' "$ROOT/tools/cores.txt")
  [ -n "${tag:-}" ] || { echo "geo is not in tools/cores.txt" >&2; exit 1; }
  dir="$CACHE/$repo/$tag"
  base="https://github.com/$repo/releases/download/$tag"
  mkdir -p "$dir"
  [ -s "$dir/$asset.sha256sum" ] || curl -fsSL --retry 3 -o "$dir/$asset.sha256sum" "$base/$asset.sha256sum"
  want=$(awk '{ print $1; exit }' "$dir/$asset.sha256sum")
  [ -n "$want" ] || { echo "$asset has no checksum in $repo $tag" >&2; exit 1; }
  if [ ! -s "$dir/$asset" ] || [ "$(digest "$dir/$asset")" != "$want" ]; then
    curl -fsSL --retry 3 -o "$dir/$asset" "$base/$asset"
    [ "$(digest "$dir/$asset")" = "$want" ] || { echo "$asset from $repo $tag does not match its checksum" >&2; exit 1; }
  fi
  printf '%s\n' "$dir/$asset"
}

pinned() {
  awk -v n="$1" '$1 == n { found = 1 } END { exit !found }' "$ROOT/tools/cores.txt"
}

extract() {
  if command -v unzip >/dev/null 2>&1; then
    unzip -q -o "$1" -d "$2"
  else
    "$(cygpath -S)/tar.exe" -xf "$1" -C "$2"
  fi
}

unpack() {
  local zip=$1 dest=$2
  rm -rf "$dest"
  mkdir -p "$dest"
  extract "$zip" "$dest"
}

tor_tree() {
  unpack "$1" "$2"
  cp "$ROOT/app/src/main/assets/tor/bridges_default.lst" "$2/"
  ( cd "$2" && find . -type f ! -name files.txt | sed 's#^\./##' | sort > files.txt )
}

pick() {
  local from=$1 name=$2 to=$3 src
  src=$(find "$from" -type f -name "$name" | head -1)
  [ -n "$src" ] || { echo "$name is missing from $from" >&2; exit 1; }
  cp "$src" "$to"
}

case "$TARGET" in
  ios)
    dest="$ROOT/ios/Frameworks"
    mkdir -p "$dest"
    for fw in Zedcore Tor HevSocks5Tunnel Aether ZedScan; do
      rm -rf "$dest/$fw.xcframework"
      extract "$(fetch ios "$fw.xcframework.zip")" "$dest"
    done
    ;;
  android)
    jni="$ROOT/app/src/main/jniLibs"
    mkdir -p "$ROOT/app/libs" "$jni"
    cp "$(fetch zedcore zedcore.aar)" "$ROOT/app/libs/zedcore.aar"
    for abi in arm64-v8a armeabi-v7a x86 x86_64; do
      mkdir -p "$jni/$abi"
      for core in tor snispoof hev zedscan openconnect; do
        extract "$(fetch "$core" "$core-android-$abi.zip")" "$jni/$abi"
      done
      if pinned aether; then
        extract "$(fetch aether "aether-android-$abi.zip")" "$jni/$abi"
      fi
    done
    unpack "$(fetch zeptun zeptun-android-jniLibs.zip)" "$CACHE/zeptun-android"
    cp -r "$CACHE/zeptun-android/jniLibs/." "$jni/"
    find "$jni" -name '*.so' -exec chmod +x {} +
    mkdir -p "$ROOT/app/geo"
    for dat in geoip.dat geosite.dat; do
      cp "$(fetch_geo "$dat")" "$ROOT/app/geo/$dat"
    done
    awk '$1 == "geo" { print $2 }' "$ROOT/tools/cores.txt" > "$ROOT/app/geo/geo.source"
    ;;
  linux|linux-x86_64|linux-arm64)
    if [ "$TARGET" = linux-arm64 ]; then a=-arm64; cronet=libcronet-linux-arm64.so; else a=; cronet=libcronet.so; fi
    bin="$ROOT/desktop/src/main/resources/bin/linux"
    mkdir -p "$bin"
    cp "$(fetch xray "xray-linux$a")" "$bin/xray"
    cp "$(fetch xray "$cronet")" "$bin/libcronet.so"
    cp "$(fetch zedscan "libzedscan-linux$a.so")" "$bin/libzedscan.so"
    cp "$(fetch hev "hev-linux$a")" "$bin/hev-socks5-tunnel"
    cp "$(fetch dns-tunnels "zeddns-linux$a")" "$bin/zeddns"
    cp "$(fetch dns-tunnels "masterdns-linux$a")" "$bin/masterdns"
    cp "$(fetch psiphon "psiphon-linux$a")" "$bin/psiphon"
    tor_tree "$(fetch tor "tor-linux$a.zip")" "$bin/tor"
    chmod +x "$bin/xray" "$bin/hev-socks5-tunnel" "$bin/zeddns" "$bin/masterdns" "$bin/psiphon"
    if pinned aether; then
      cp "$(fetch aether "aether-linux$a")" "$bin/aether"
      chmod +x "$bin/aether"
    fi
    ;;
  windows|windows-x86_64|windows-arm64)
    bin="$ROOT/desktop/src/main/resources/bin/windows"
    mkdir -p "$bin"
    if [ "$TARGET" = windows-arm64 ]; then
      a=-arm64; cronet=libcronet-windows-arm64.dll
      rm -f "$bin/msys-2.0.dll"
      zeptun=zeptun-windows-arm64.zip; hev=hev-windows-arm64.zip; hev_files="hev-socks5-tunnel.exe"
    else
      a=; cronet=libcronet.dll
      zeptun=zeptun-windows-x86_64.zip; hev=hev-windows.zip; hev_files="hev-socks5-tunnel.exe msys-2.0.dll"
    fi
    cp "$(fetch xray "xray-windows$a.exe")" "$bin/xray.exe"
    cp "$(fetch xray "$cronet")" "$bin/libcronet.dll"
    cp "$(fetch zedscan "zedscan-windows$a.dll")" "$bin/zedscan.dll"
    unpack "$(fetch zeptun "$zeptun")" "$CACHE/zeptun-windows"
    for f in zeptun.exe wintun.dll wintun-LICENSE.txt; do pick "$CACHE/zeptun-windows" "$f" "$bin/$f"; done
    unpack "$(fetch hev "$hev")" "$CACHE/hev-windows"
    for f in $hev_files; do pick "$CACHE/hev-windows" "$f" "$bin/$f"; done
    cp "$(fetch dns-tunnels "zeddns-windows$a.exe")" "$bin/zeddns.exe"
    cp "$(fetch dns-tunnels "masterdns-windows$a.exe")" "$bin/masterdns.exe"
    cp "$(fetch psiphon "psiphon-windows$a.exe")" "$bin/psiphon.exe"
    unpack "$(fetch openconnect openconnect-windows.zip)" "$bin/openconnect"
    tor_tree "$(fetch tor tor-windows.zip)" "$bin/tor"
    if pinned aether; then
      cp "$(fetch aether "aether-windows$a.exe")" "$bin/aether.exe"
    fi
    ;;
  macos-arm64|macos-x86_64)
    arch=${TARGET#macos-}
    bin="$ROOT/desktop/src/main/resources/bin/macos"
    mkdir -p "$bin"
    cp "$(fetch xray "xray-macos-$arch")" "$bin/xray"
    cp "$(fetch zeptun zeptun-darwin-universal)" "$bin/zeptun"
    cp "$(fetch dns-tunnels "zeddns-macos-$arch")" "$bin/zeddns"
    cp "$(fetch dns-tunnels "masterdns-macos-$arch")" "$bin/masterdns"
    cp "$(fetch psiphon "psiphon-macos-$arch")" "$bin/psiphon"
    cp "$(fetch hev "hev-macos-$arch")" "$bin/hev-socks5-tunnel"
    cp "$(fetch zedscan "libzedscan-macos-$arch.dylib")" "$bin/libzedscan.dylib"
    tor_tree "$(fetch tor "tor-macos-$arch.zip")" "$bin/tor"
    chmod +x "$bin/xray" "$bin/zeptun" "$bin/zeddns" "$bin/masterdns" "$bin/psiphon" "$bin/hev-socks5-tunnel"
    if pinned aether; then
      cp "$(fetch aether "aether-macos-$arch")" "$bin/aether"
      chmod +x "$bin/aether"
    fi
    ;;
  *)
    echo "unknown target $TARGET" >&2
    exit 1
    ;;
esac
echo "cores for $TARGET are in place"
