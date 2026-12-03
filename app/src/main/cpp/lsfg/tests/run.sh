#!/bin/sh
# Builds and runs the LSFG pacer tests with the host C++ compiler (CXX, default c++).
set -e
cd "$(dirname "$0")"
OUT="${TMPDIR:-/tmp}/lsfg-pacer-test"
rm -rf "$OUT"
mkdir -p "$OUT"
CXX="${CXX:-c++}"
$CXX -std=c++17 -Wall -Wextra -g -O1 ${SANITIZE--fsanitize=address,undefined} -fno-omit-frame-pointer \
    -o "$OUT/test_pacer" ../lsfg_pacer.cpp test_pacer.cpp
"$OUT/test_pacer"
