#!/usr/bin/env bash
# Tests the locale shim (app/src/main/cpp/gamenative_locale.c) on a connected arm64 Android device: builds
# tools/gamenative_locale_test.c and the shim with the NDK, runs the test with the shim preloaded (it must pass) and
# without it (it must fail: that's bionic's behaviour the shim fixes).
#
# Prerequisites: adb with one device (or ANDROID_SERIAL set), and the NDK as in build-gamenative-locale.sh.
set -euo pipefail

APP="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
NDK="${ANDROID_NDK_HOME:-$HOME/Android/Sdk/ndk/27.3.13750724}"
HOST_TAG="${HOST_TAG:-$(ls "$NDK/toolchains/llvm/prebuilt" | head -n 1)}"
BIN="$NDK/toolchains/llvm/prebuilt/$HOST_TAG/bin"
CLANG="$BIN/clang"
[ -x "$CLANG" ] || CLANG="$BIN/clang.exe"
out="$(mktemp -d)"
remote=/data/local/tmp/gamenative-locale-test

# Relative source paths, so that a Windows clang run from Git Bash can read them too.
cd "$APP"
"$CLANG" --target=aarch64-linux-android26 -shared -fPIC -O2 -Wall \
    -o "$out/libgamenative_locale.so" app/src/main/cpp/gamenative_locale.c -ldl
"$CLANG" --target=aarch64-linux-android26 -O2 -Wall -o "$out/locale_test" tools/gamenative_locale_test.c

adb shell "mkdir -p $remote"
adb push "$out/libgamenative_locale.so" "$out/locale_test" "$remote/" > /dev/null
adb shell "chmod 755 $remote/locale_test"

echo "== with the shim"
adb shell "LD_PRELOAD=$remote/libgamenative_locale.so $remote/locale_test"
echo "== without the shim (must fail)"
if adb shell "$remote/locale_test"; then
    echo "the test passed without the shim, so it doesn't test the shim"
    exit 1
fi
adb shell "rm -r $remote"
rm -r "$out"
echo "locale shim test: OK"
