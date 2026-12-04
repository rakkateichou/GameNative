#!/usr/bin/env bash
# On-device check that a mouse drives the game's cursor in touchscreen mode. Start a game whose container has
# touchscreen mode on, wait until it shows something, then run this (rooted device: uinput needs root).
#
# It builds tools/test_mouse.c with the NDK, plugs in a virtual USB mouse (what a companion app's touchpad is to
# Android), moves it over the game without a button held, and checks that GameNative took pointer capture. Without
# capture, touchscreen mode ignored a moving mouse: the game's cursor only followed a click-and-drag, Android's own
# arrow showed next to it, and pushing it against the top edge pulled down the status bar.
#
# Prerequisites: adb with one device (or ANDROID_SERIAL set), and the NDK as in build-gamenative-locale.sh.
set -euo pipefail

APP="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
NDK="${ANDROID_NDK_HOME:-$HOME/Android/Sdk/ndk/27.3.13750724}"
HOST_TAG="${HOST_TAG:-$(ls "$NDK/toolchains/llvm/prebuilt" | head -n 1)}"
BIN="$NDK/toolchains/llvm/prebuilt/$HOST_TAG/bin"
CLANG="$BIN/clang"
[ -x "$CLANG" ] || CLANG="$BIN/clang.exe"
remote=/data/local/tmp/gamenative-test-mouse

# A relative, ignored output dir: a Windows clang run from Git Bash can't write to an MSYS /tmp path.
cd "$APP"
out=build/test-mouse
mkdir -p "$out"
"$CLANG" --target=aarch64-linux-android26 -O2 -Wall -o "$out/test_mouse" tools/test_mouse.c
adb push "$out/test_mouse" "$remote" > /dev/null
adb shell "chmod 755 $remote"
rm -r "$out"

focus=$(adb shell dumpsys window | grep -m1 "mCurrentFocus=.*app.gamenative" || true)
[ -n "$focus" ] || { echo "GameNative's game screen doesn't have the focus; start a game first"; exit 1; }
capture() { adb shell dumpsys input | grep -m1 "Pointer Capture Requested" | tr -d '\r' | awk '{print $NF}'; }
echo "pointer capture before: $(capture)"

# 40 small moves right and down, no button: Android sends hover events, the ones touchscreen mode used to ignore.
moves=""
for _ in $(seq 40); do moves+=$'m 12 6\ns 15\n'; done
printf '%ss 500\n' "$moves" | adb shell "su -c $remote"
after=$(capture)
echo "pointer capture after moving the mouse: $after"
adb shell "rm $remote"
if [ "$after" != true ]; then
    echo "FAIL: the mouse moved over the game but GameNative didn't capture it"
    exit 1
fi
echo "mouse capture test: OK (check on screen that the game's cursor moved and no Android arrow shows)"
