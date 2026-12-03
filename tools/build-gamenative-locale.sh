#!/usr/bin/env bash
# Builds libgamenative_locale.so (the LD_PRELOAD locale shim for bionic Wine
# containers, see app/src/main/cpp/gamenative_locale.c) for arm64 and installs it
# into app/src/main/jniLibs, which is what the app packages. Test it on a device
# with tools/test-gamenative-locale.sh.
#
# Prerequisites:
#   - Android NDK r27c (matches ndkVersion in app/build.gradle.kts); set
#     ANDROID_NDK_HOME or let the script probe $HOME/Android/Sdk/ndk/27.3.13750724.
set -euo pipefail

APP="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
NDK="${ANDROID_NDK_HOME:-$HOME/Android/Sdk/ndk/27.3.13750724}"
HOST_TAG="${HOST_TAG:-$(ls "$NDK/toolchains/llvm/prebuilt" | head -n 1)}"
BIN="$NDK/toolchains/llvm/prebuilt/$HOST_TAG/bin"
src_dir="$APP/app/src/main/cpp"

# Compile from the source directory so the artifact records a plain file name.
cd "$src_dir"
"$BIN/clang" --target=aarch64-linux-android26 -shared -fPIC -O2 -Wall \
    -Wl,-z,max-page-size=16384 \
    -o ../jniLibs/arm64-v8a/libgamenative_locale.so gamenative_locale.c -ldl

echo "built: $APP/app/src/main/jniLibs/arm64-v8a/libgamenative_locale.so"
